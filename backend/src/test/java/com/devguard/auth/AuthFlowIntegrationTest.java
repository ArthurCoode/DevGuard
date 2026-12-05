package com.devguard.auth;

import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Fluxo completo de autenticação e sessões (spec 3.1 e 3.2). */
class AuthFlowIntegrationTest extends IntegrationTest {

    @Test
    void cadastroCriaOrganizacaoComUsuarioComoOwner() throws Exception {
        Account arthur = register("Arthur");

        getAs(arthur, "/api/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations.length()").value(1))
                .andExpect(jsonPath("$.organizations[0].role").value("OWNER"));
    }

    @Test
    void cadastroComEmailRepetidoRetorna409MesmoComMaiusculas() throws Exception {
        Account arthur = register("Arthur");

        postPublic("/api/auth/register", json("name", "Outro", "email", arthur.email().toUpperCase(),
                "password", PASSWORD, "organizationName", "X"))
                .andExpect(status().isConflict());
    }

    @Test
    void requisicaoSemTokenRetorna401() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenComAssinaturaAdulteradaRetorna401() throws Exception {
        Account arthur = register("Arthur");
        String token = arthur.accessToken();
        String adulterado = token.substring(0, token.lastIndexOf('.') + 1) + "assinaturaFalsa";

        mvc.perform(get("/api/me").header("Authorization", "Bearer " + adulterado))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutInvalidaOAccessTokenNaHora() throws Exception {
        Account arthur = register("Arthur");

        postAs(arthur, "/api/auth/logout", "{}").andExpect(status().isNoContent());
        getAs(arthur, "/api/me").andExpect(status().isUnauthorized());
    }

    @Test
    void refreshEntregaNovoParDeTokens() throws Exception {
        Account arthur = register("Arthur");

        String response = body(postPublic("/api/auth/refresh", json("refreshToken", arthur.refreshToken()))
                .andExpect(status().isOk()));
        String newRefresh = JsonPath.read(response, "$.refreshToken");
        String newAccess = JsonPath.read(response, "$.accessToken");

        assertThat(newRefresh).isNotEqualTo(arthur.refreshToken());
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + newAccess))
                .andExpect(status().isOk());
    }

    /**
     * Dentro da janela de tolerância (10s), reusar o token anterior é tratado
     * como requisição duplicada do próprio cliente: recusa, mas NÃO derruba a sessão.
     */
    @Test
    void reusoImediatoDoRefreshAnteriorRecusaSemDerrubarASessao() throws Exception {
        Account arthur = register("Arthur");
        String response = body(postPublic("/api/auth/refresh", json("refreshToken", arthur.refreshToken())));
        String newAccess = JsonPath.read(response, "$.accessToken");

        postPublic("/api/auth/refresh", json("refreshToken", arthur.refreshToken()))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/me").header("Authorization", "Bearer " + newAccess))
                .andExpect(status().isOk());
    }

    /**
     * Fora da janela, reusar um refresh token já trocado é sinal de roubo:
     * a sessão inteira cai, inclusive o par de tokens novo.
     *
     * Em vez de esperar 10s de verdade, "envelhecemos" a sessão direto no
     * banco. Testes não devem depender de sleep: ficam lentos e instáveis.
     */
    @Test
    void reusoTardioDoRefreshAnteriorDerrubaASessaoInteira() throws Exception {
        Account arthur = register("Arthur");
        String response = body(postPublic("/api/auth/refresh", json("refreshToken", arthur.refreshToken())));
        String newAccess = JsonPath.read(response, "$.accessToken");

        jdbc.update("update sessions set last_used_at = now() - interval '1 minute' where user_id = ?",
                arthur.userId());

        postPublic("/api/auth/refresh", json("refreshToken", arthur.refreshToken()))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/me").header("Authorization", "Bearer " + newAccess))
                .andExpect(status().isUnauthorized());

        Integer alertas = jdbc.queryForObject(
                "select count(*) from audit_logs where action = 'auth.session.reuse_detected' and actor_user_id = ?",
                Integer.class, arthur.userId());
        assertThat(alertas).isEqualTo(1);
    }

    @Test
    void loginBloqueiaAposCincoFalhasMesmoComSenhaCorretaDepois() throws Exception {
        Account arthur = register("Arthur");
        String wrong = json("email", arthur.email(), "password", "senha-errada");

        for (int i = 0; i < 5; i++) {
            postPublic("/api/auth/login", wrong).andExpect(status().isUnauthorized());
        }
        postPublic("/api/auth/login", json("email", arthur.email(), "password", PASSWORD))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void sessaoRevogadaPeloUsuarioDeixaDeFuncionar() throws Exception {
        Account arthur = register("Arthur");
        String sessions = body(getAs(arthur, "/api/me/sessions").andExpect(status().isOk()));
        String sessionId = JsonPath.read(sessions, "$[0].id");

        deleteAs(arthur, "/api/me/sessions/" + sessionId).andExpect(status().isNoContent());
        getAs(arthur, "/api/me").andExpect(status().isUnauthorized());
    }

    @Test
    void naoEhPossivelRevogarSessaoDeOutroUsuario() throws Exception {
        Account arthur = register("Arthur");
        Account maria = register("Maria");
        String sessionsDoArthur = body(getAs(arthur, "/api/me/sessions"));
        String sessionId = JsonPath.read(sessionsDoArthur, "$[0].id");

        deleteAs(maria, "/api/me/sessions/" + sessionId).andExpect(status().isNotFound());
        getAs(arthur, "/api/me").andExpect(status().isOk());
    }
}
