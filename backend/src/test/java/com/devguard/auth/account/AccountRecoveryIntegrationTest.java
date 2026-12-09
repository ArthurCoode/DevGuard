package com.devguard.auth.account;

import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Esqueci minha senha" e "confirmar e-mail" de ponta a ponta: HTTP real,
 * Spring Security real, banco real (Testcontainers).
 *
 * De onde vem o token nos testes? Do evento AccountEmailRequested, que o
 * serviço publica para o AccountMailer. @RecordApplicationEvents grava os
 * eventos do teste: lemos o token dali, sem servidor de e-mail.
 */
@RecordApplicationEvents
class AccountRecoveryIntegrationTest extends IntegrationTest {

    private static final String NEW_PASSWORD = "senha-nova-e-forte-456";

    @Autowired
    private ApplicationEvents applicationEvents;

    private Account arthur;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
    }

    private List<AccountEmailRequested> emails(AccountTokenPurpose purpose) {
        return applicationEvents.stream(AccountEmailRequested.class)
                .filter(event -> event.purpose() == purpose)
                .toList();
    }

    private String requestReset(String email) throws Exception {
        postPublic("/api/auth/password/forgot", json("email", email)).andExpect(status().isAccepted());
        return emails(AccountTokenPurpose.PASSWORD_RESET).getLast().token();
    }

    @Test
    void esqueciASenhaRespondeIgualExistaOuNaoOEmail() throws Exception {
        // E-mail que não existe: mesmo 202, e nenhum e-mail sai.
        postPublic("/api/auth/password/forgot", json("email", "ninguem-" + arthur.email()))
                .andExpect(status().isAccepted());
        assertEquals(0, emails(AccountTokenPurpose.PASSWORD_RESET).size());

        // E-mail que existe (com maiúsculas: a busca normaliza): mesmo 202, e o e-mail sai para a pessoa certa.
        postPublic("/api/auth/password/forgot", json("email", arthur.email().toUpperCase()))
                .andExpect(status().isAccepted());
        List<AccountEmailRequested> sent = emails(AccountTokenPurpose.PASSWORD_RESET);
        assertEquals(1, sent.size());
        assertEquals(arthur.email(), sent.getFirst().email());
        // O banco guarda o hash, nunca o token.
        Integer plain = jdbc.queryForObject("select count(*) from account_tokens where token_hash = ?",
                Integer.class, sent.getFirst().token());
        assertEquals(0, plain);
    }

    @Test
    void redefinirTrocaASenhaDerrubaTodasAsSessoesEOLinkSoVaiUmaVez() throws Exception {
        String token = requestReset(arthur.email());

        postPublic("/api/auth/password/reset", json("token", token, "password", NEW_PASSWORD))
                .andExpect(status().isNoContent());

        // A sessão que estava aberta caiu: o access token e o refresh token antigos não valem mais.
        getAs(arthur, "/api/me").andExpect(status().isUnauthorized());
        postPublic("/api/auth/refresh", json("refreshToken", arthur.refreshToken()))
                .andExpect(status().isUnauthorized());

        // Senha antiga não entra; a nova entra.
        postPublic("/api/auth/login", json("email", arthur.email(), "password", PASSWORD))
                .andExpect(status().isUnauthorized());
        postPublic("/api/auth/login", json("email", arthur.email(), "password", NEW_PASSWORD))
                .andExpect(status().isOk());

        // O mesmo link de novo: recusado.
        postPublic("/api/auth/password/reset", json("token", token, "password", "outra-senha-789"))
                .andExpect(status().isBadRequest());

        // Chegar o link na caixa de entrada prova que o e-mail é dele: fica confirmado.
        Boolean verified = jdbc.queryForObject("select email_verified_at is not null from users where id = ?",
                Boolean.class, arthur.userId());
        assertTrue(verified);
    }

    @Test
    void pedidoNovoInvalidaOAnteriorELinkVencidoNaoFunciona() throws Exception {
        String first = requestReset(arthur.email());
        String second = requestReset(arthur.email());

        postPublic("/api/auth/password/reset", json("token", first, "password", NEW_PASSWORD))
                .andExpect(status().isBadRequest());

        // Vence o segundo "na mão" (no banco do teste) e confere que ele também é recusado.
        jdbc.update("update account_tokens set expires_at = now() - interval '1 minute' where user_id = ?",
                arthur.userId());
        postPublic("/api/auth/password/reset", json("token", second, "password", NEW_PASSWORD))
                .andExpect(status().isBadRequest());

        // Token inventado e senha curta demais também são recusados.
        postPublic("/api/auth/password/reset", json("token", "token-que-nao-existe", "password", NEW_PASSWORD))
                .andExpect(status().isBadRequest());
        String third = requestReset(arthur.email());
        postPublic("/api/auth/password/reset", json("token", third, "password", "curta"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void limitaOsPedidosPorHoraSemRevelarNada() throws Exception {
        for (int i = 0; i < AccountService.MAX_EMAILS_PER_HOUR + 2; i++) {
            postPublic("/api/auth/password/forgot", json("email", arthur.email())).andExpect(status().isAccepted());
        }
        // Todas as respostas foram 202, mas só saíram 3 e-mails.
        assertEquals(AccountService.MAX_EMAILS_PER_HOUR, emails(AccountTokenPurpose.PASSWORD_RESET).size());
    }

    @Test
    void confirmarEmailPeloLinkMesmoSemEstarLogado() throws Exception {
        getAs(arthur, "/api/me").andExpect(jsonPath("$.emailVerified").value(false));

        postAs(arthur, "/api/me/email-verification", "{}").andExpect(status().isAccepted());
        String token = emails(AccountTokenPurpose.EMAIL_VERIFICATION).getLast().token();

        // Um token de SENHA não confirma e-mail (propósito errado).
        String resetToken = requestReset(arthur.email());
        postPublic("/api/auth/email/verify", json("token", resetToken)).andExpect(status().isBadRequest());

        // Sem login (o link pode ser aberto no celular): confirma.
        postPublic("/api/auth/email/verify", json("token", token)).andExpect(status().isNoContent());
        getAs(arthur, "/api/me").andExpect(jsonPath("$.emailVerified").value(true));

        // Já confirmado: reenviar não faz sentido, e o mesmo link não vale de novo.
        postAs(arthur, "/api/me/email-verification", "{}").andExpect(status().isConflict());
        postPublic("/api/auth/email/verify", json("token", token)).andExpect(status().isBadRequest());

        // Reenviar exige login.
        postPublic("/api/me/email-verification", "{}").andExpect(status().isUnauthorized());
    }
}
