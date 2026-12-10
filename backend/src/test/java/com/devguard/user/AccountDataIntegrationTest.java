package com.devguard.user;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccountDataIntegrationTest extends IntegrationTest {

    private ResultActions deleteAccount(Account account, String password, String confirmation) throws Exception {
        return mvc.perform(delete("/api/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("password", password, "confirmation", confirmation)));
    }

    @Test
    void exportaOsDadosPessoaisComoArquivo() throws Exception {
        Account arthur = register("Arthur");
        createProject(arthur, "Loja");
        getAs(arthur, "/api/me/export")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("attachment;")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.user.email").value(arthur.email()))
                .andExpect(jsonPath("$.user.password_hash").doesNotExist())
                .andExpect(jsonPath("$.organizations", hasSize(1)))
                .andExpect(jsonPath("$.organizations[0].role").value("OWNER"))
                .andExpect(jsonPath("$.sessions", hasSize(1)))
                .andExpect(jsonPath("$.activity[?(@.action == 'project.created')]", hasSize(1)));
    }

    @Test
    void pedeSenhaEConfirmacao() throws Exception {
        Account arthur = register("Arthur");
        deleteAccount(arthur, PASSWORD, "excluir").andExpect(status().isBadRequest());
        deleteAccount(arthur, "senha-errada", "EXCLUIR").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Senha incorreta."));
        getAs(arthur, "/api/me").andExpect(status().isOk());
    }

    @Test
    void unicoDonoDeTimeComOutrasPessoasPrecisaPassarAPosseAntes() throws Exception {
        Account arthur = register("Arthur");
        Account maria = register("Maria");
        addMember(arthur.organizationId(), maria.userId(), Role.DEVELOPER);

        deleteAccount(arthur, PASSWORD, "EXCLUIR").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("Empresa de Arthur")));

        changeRole(arthur.organizationId(), maria.userId(), Role.OWNER);
        deleteAccount(arthur, PASSWORD, "EXCLUIR").andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM organizations WHERE id = ?", arthur.organizationId())).isEqualTo(1);
    }

    @Test
    void excluiContaEOrganizacaoSoDeleEAnonimizaOHistoricoDoTime() throws Exception {
        Account arthur = register("Arthur");
        Account maria = register("Maria");
        String mariaProjects = projectsUrl(maria.organizationId());
        addMember(maria.organizationId(), arthur.userId(), Role.ADMIN);
        postAs(arthur, mariaProjects, json("name", "Projeto do Arthur")).andExpect(status().isCreated());

        deleteAccount(arthur, PASSWORD, "EXCLUIR").andExpect(status().isNoContent());

        assertThat(count("SELECT count(*) FROM users WHERE id = ?", arthur.userId())).isZero();
        assertThat(count("SELECT count(*) FROM organizations WHERE id = ?", arthur.organizationId())).isZero();
        assertThat(count("SELECT count(*) FROM sessions WHERE user_id = ?", arthur.userId())).isZero();
        assertThat(count("SELECT count(*) FROM memberships WHERE user_id = ?", arthur.userId())).isZero();

        // O projeto que ele criou no time da Maria continua, e o histórico fica sem autor e sem IP.
        assertThat(count("SELECT count(*) FROM projects WHERE organization_id = ?", maria.organizationId())).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM audit_logs WHERE organization_id = ? AND action = 'project.created'
                  AND actor_user_id IS NULL AND ip_address IS NULL
                """, maria.organizationId())).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM audit_logs WHERE organization_id = ? AND action = 'user.account_deleted'
                """, maria.organizationId())).isEqualTo(1);

        getAs(arthur, "/api/me").andExpect(status().isUnauthorized());
        postPublic("/api/auth/login", json("email", arthur.email(), "password", PASSWORD))
                .andExpect(status().isUnauthorized());
        postPublic("/api/auth/refresh", json("refreshToken", arthur.refreshToken()))
                .andExpect(status().isUnauthorized());
    }

    private long count(String sql, UUID arg) {
        return jdbc.queryForObject(sql, Long.class, arg);
    }
}
