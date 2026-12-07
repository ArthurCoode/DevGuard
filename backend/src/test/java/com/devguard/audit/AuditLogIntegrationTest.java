package com.devguard.audit;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Histórico de auditoria (spec 14.4): o que as ações do sistema gravaram
 * aparece legível, na ordem certa, só para quem pode ver e só da própria
 * organização.
 */
class AuditLogIntegrationTest extends IntegrationTest {

    private Account arthur;
    private Account maria;
    private String auditUrl;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        maria = register("Maria");
        auditUrl = "/api/organizations/" + arthur.organizationId() + "/audit-logs";

        // Roteiro: cadastro (user.registered) -> projeto -> chave -> Maria entra e é promovida.
        UUID projectId = createProject(arthur, "Loja");
        createApiKey(arthur, projectsUrl(arthur.organizationId()) + "/" + projectId);
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);
        patchAs(arthur, "/api/organizations/" + arthur.organizationId() + "/members/" + maria.userId(),
                json("role", "DEVELOPER"))
                .andExpect(status().isOk());
    }

    @Test
    void mostraQuemFezOQueEmQueDoMaisRecenteParaOMaisAntigo() throws Exception {
        getAs(arthur, auditUrl)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(4)))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()))
                // 1º: a promoção da Maria. O alvo é uma PESSOA: o nome vem do JOIN com users.
                .andExpect(jsonPath("$.items[0].action").value("member.role_changed"))
                .andExpect(jsonPath("$.items[0].category").value("member"))
                .andExpect(jsonPath("$.items[0].actor.name").value("Arthur"))
                .andExpect(jsonPath("$.items[0].targetLabel").value("Maria"))
                .andExpect(jsonPath("$.items[0].details.from").value("VIEWER"))
                .andExpect(jsonPath("$.items[0].details.to").value("DEVELOPER"))
                // 2º: a chave, ligada ao projeto pelo projectId do metadata.
                .andExpect(jsonPath("$.items[1].action").value("api_key.created"))
                .andExpect(jsonPath("$.items[1].targetLabel").value("backend"))
                .andExpect(jsonPath("$.items[1].project.name").value("Loja"))
                // details sai como OBJETO JSON, não como texto com aspas escapadas.
                // (o prefixo é só o comecinho da chave, "dg_" + alguns caracteres — nunca a chave inteira)
                .andExpect(jsonPath("$.items[1].details.prefix").value(startsWith("dg_")))
                .andExpect(jsonPath("$.items[2].action").value("project.created"))
                .andExpect(jsonPath("$.items[2].project.name").value("Loja"))
                .andExpect(jsonPath("$.items[3].action").value("user.registered"));
    }

    @Test
    void filtraPorCategoriaEPorAutor() throws Exception {
        getAs(arthur, auditUrl + "?category=api_key")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[*].category", everyItem(is("api_key"))));

        // Várias categorias de uma vez: a tela agrupa "Equipe" = member + invitation + user.
        getAs(arthur, auditUrl + "?category=member,project")
                .andExpect(jsonPath("$.items", hasSize(2)));

        // A Maria vira ADMIN e cria um projeto: o filtro por autor mostra só o que ELA fez.
        changeRole(arthur.organizationId(), maria.userId(), Role.ADMIN);
        postAs(maria, projectsUrl(arthur.organizationId()), json("name", "ERP")).andExpect(status().isCreated());
        getAs(arthur, auditUrl + "?actor=" + maria.userId())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].action").value("project.created"))
                .andExpect(jsonPath("$.items[0].actor.name").value("Maria"));

        getAs(arthur, auditUrl + "?category=qualquer_coisa").andExpect(status().isBadRequest());
    }

    @Test
    void paginaComCursorSemRepetirNemPular() throws Exception {
        List<String> all = JsonPath.read(body(getAs(arthur, auditUrl)), "$.items[*].id");

        List<String> paged = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String response = body(getAs(arthur, auditUrl + "?limit=3" + (cursor == null ? "" : "&cursor=" + cursor))
                    .andExpect(status().isOk()));
            paged.addAll(JsonPath.read(response, "$.items[*].id"));
            cursor = JsonPath.read(response, "$.nextCursor");
            pages++;
        } while (cursor != null && pages < 10);

        assertEquals(2, pages, "4 registros com limit=3 = 2 páginas");
        // Mesma lista, mesma ordem: nenhum repetido, nenhum perdido.
        assertEquals(all, paged);

        getAs(arthur, auditUrl + "?cursor=isso-nao-e-um-cursor").andExpect(status().isBadRequest());
    }

    @Test
    void soAdminLeEUmaOrganizacaoNaoVeAOutra() throws Exception {
        // Maria é DEVELOPER: membro, mas o histórico (com IPs e e-mails) é de ADMIN.
        getAs(maria, auditUrl).andExpect(status().isForbidden());

        // Quem não é membro nem descobre que a organização existe.
        Account outsider = register("Fora");
        getAs(outsider, auditUrl).andExpect(status().isNotFound());

        // E o histórico da organização dele só tem o que é dele.
        String own = body(getAs(outsider, "/api/organizations/" + outsider.organizationId() + "/audit-logs")
                .andExpect(status().isOk()));
        List<String> actions = JsonPath.read(own, "$.items[*].action");
        assertEquals(List.of("user.registered"), actions);
        String actorName = JsonPath.read(own, "$.items[0].actor.name");
        assertEquals("Fora", actorName);
        String ip = JsonPath.read(own, "$.items[0].ipAddress");
        assertNotNull(ip);
        assertTrue(!ip.isBlank(), "o IP de quem fez a ação fica registrado");
    }
}
