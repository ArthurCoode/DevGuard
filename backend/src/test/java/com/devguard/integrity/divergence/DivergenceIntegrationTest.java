package com.devguard.integrity.divergence;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gestão de divergências (spec 7.7 e 7.8): status com justificativa,
 * responsável, gravidade, comentários, histórico, filtros, paginação e resumo.
 *
 * Cada teste começa com 3 divergências reais, criadas executando uma regra
 * (pedido 1: valor; pedido 2: ausente no ERP; pedido 3: status).
 */
class DivergenceIntegrationTest extends IntegrationTest {

    private static final String CHECKOUT = """
            order_id;total_amount;payment_status
            1;10,00;paid
            2;20,00;paid
            3;30,00;paid
            """;
    private static final String ERP = """
            pedido_id;valor_total;status_pagamento
            1;9,00;PAGO
            3;30,00;PENDENTE
            """;

    private Account arthur;
    private Account dev;
    private Account viewer;
    private String projectUrl;
    private String divergencesUrl;
    private String ruleId;
    private String valueId;    // pedido 1
    private String missingId;  // pedido 2
    private String statusId;   // pedido 3

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        dev = register("Dev");
        viewer = register("Visitante");
        addMember(arthur.organizationId(), dev.userId(), Role.DEVELOPER);
        addMember(arthur.organizationId(), viewer.userId(), Role.VIEWER);

        UUID projectId = createProject(arthur, "Loja");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + projectId;
        divergencesUrl = projectUrl + "/divergences";
        List<String> production = JsonPath.read(body(getAs(arthur, projectUrl)),
                "$.environments[?(@.slug == 'production')].id");
        String checkout = uploadCsv("Checkout", CHECKOUT, production.getFirst());
        String erp = uploadCsv("ERP", ERP, production.getFirst());

        ruleId = JsonPath.read(body(postAs(arthur, projectUrl + "/integrity-rules", """
                {"name": "Pedidos x ERP",
                 "left": {"sourceId": "%s"}, "right": {"sourceId": "%s"},
                 "key": {"left": "order_id", "right": "pedido_id"},
                 "comparisons": [
                   {"left": "total_amount", "right": "valor_total", "type": "NUMBER"},
                   {"left": "payment_status", "right": "status_pagamento", "type": "STATUS",
                    "statusMap": {"paid": "PAGO"}}
                 ],
                 "frequencyMinutes": 60}
                """.formatted(checkout, erp)).andExpect(status().isCreated())), "$.id");
        runRule();

        String list = body(getAs(arthur, divergencesUrl).andExpect(status().isOk()));
        valueId = idOf(list, "VALUE_MISMATCH");
        missingId = idOf(list, "MISSING_IN_RIGHT");
        statusId = idOf(list, "STATUS_MISMATCH");
    }

    // ------------------------------------------------------------------ status

    @Test
    void fluxoCompletoComJustificativaEHistorico() throws Exception {
        postAs(dev, statusUrl(valueId), json("status", "INVESTIGATING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.divergence.status").value("INVESTIGATING"));

        // Fechar sem dizer o porquê: recusado.
        postAs(dev, statusUrl(valueId), json("status", "RESOLVED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("justificativa")));

        postAs(dev, statusUrl(valueId), json("status", "RESOLVED", "note", "Valor corrigido manualmente no ERP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.divergence.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolutionNote").value("Valor corrigido manualmente no ERP"))
                .andExpect(jsonPath("$.resolvedBy.name").value("Dev"))
                .andExpect(jsonPath("$.resolvedAt").exists())
                .andExpect(jsonPath("$.events[*].action").value(contains("DETECTED", "STATUS_CHANGED", "STATUS_CHANGED")))
                .andExpect(jsonPath("$.events[0].actor").value(nullValue()))   // o motor
                .andExpect(jsonPath("$.events[2].actor.name").value("Dev"))
                .andExpect(jsonPath("$.events[2].fromStatus").value("INVESTIGATING"))
                .andExpect(jsonPath("$.events[2].toStatus").value("RESOLVED"));

        // Reabrir limpa a resolução (o texto continua no histórico).
        postAs(arthur, statusUrl(valueId), json("status", "INVESTIGATING"))
                .andExpect(jsonPath("$.resolutionNote").value(nullValue()))
                .andExpect(jsonPath("$.resolvedBy").value(nullValue()))
                .andExpect(jsonPath("$.events", hasSize(4)));

        postAs(dev, statusUrl(valueId), json("status", "INVESTIGATING"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("já está")));

        Integer audits = jdbc.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE action = 'divergence.status_changed' AND target_id = ?::uuid",
                Integer.class, valueId);
        assertEquals(3, audits);
    }

    /** Marcaram como resolvida, mas o dado continua errado: a próxima execução reabre. */
    @Test
    void resolvidaQueContinuaErradaReabreNaProximaExecucao() throws Exception {
        postAs(dev, statusUrl(missingId), json("status", "RESOLVED", "note", "Achei que tinha reenviado"))
                .andExpect(status().isOk());

        runRule();

        getAs(dev, divergencesUrl + "/" + missingId)
                .andExpect(jsonPath("$.divergence.status").value("NEW"))
                .andExpect(jsonPath("$.resolutionNote").value(nullValue()))
                .andExpect(jsonPath("$.events[-1].action").value("REAPPEARED"))
                .andExpect(jsonPath("$.events[-1].fromStatus").value("RESOLVED"))
                .andExpect(jsonPath("$.events[-1].toStatus").value("NEW"));
    }

    @Test
    void ignoradaContinuaIgnoradaNasProximasExecucoes() throws Exception {
        postAs(dev, statusUrl(statusId), json("status", "IGNORED", "note", "ERP atualiza status só no dia seguinte"))
                .andExpect(status().isOk());
        runRule();
        getAs(dev, divergencesUrl + "/" + statusId)
                .andExpect(jsonPath("$.divergence.status").value("IGNORED"))
                .andExpect(jsonPath("$.divergence.occurrenceCount").value(2));
    }

    // ------------------------------------------------------------- responsável

    @Test
    void atribuiFiltraERemoveResponsavel() throws Exception {
        putAs(arthur, assigneeUrl(valueId), "{\"userId\": \"" + dev.userId() + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.divergence.assignee.name").value("Dev"))
                .andExpect(jsonPath("$.events[-1].action").value("ASSIGNED"))
                .andExpect(jsonPath("$.events[-1].note").value("Dev"));

        // Mesma pessoa de novo: nada muda, nenhum evento repetido.
        putAs(arthur, assigneeUrl(valueId), "{\"userId\": \"" + dev.userId() + "\"}")
                .andExpect(jsonPath("$.events", hasSize(2)));

        getAs(dev, divergencesUrl + "?assignee=me")
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(valueId));
        getAs(dev, divergencesUrl + "?assignee=none").andExpect(jsonPath("$.items", hasSize(2)));
        getAs(dev, divergencesUrl + "?assignee=fulano").andExpect(status().isBadRequest());

        putAs(dev, assigneeUrl(valueId), "{\"userId\": null}")
                .andExpect(jsonPath("$.divergence.assignee").value(nullValue()))
                .andExpect(jsonPath("$.events[-1].action").value("UNASSIGNED"));
    }

    @Test
    void soAtribuiAMembroQuePodeAgir() throws Exception {
        putAs(arthur, assigneeUrl(valueId), "{\"userId\": \"" + viewer.userId() + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("DEVELOPER")));

        Account estranho = register("Estranho");
        putAs(arthur, assigneeUrl(valueId), "{\"userId\": \"" + estranho.userId() + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("não é membro")));
    }

    // ---------------------------------------------- gravidade e comentários

    /** Ajuste humano de gravidade sobrevive às execuções seguintes. */
    @Test
    void gravidadeAjustadaNaoESobrescritaPeloMotor() throws Exception {
        putAs(dev, divergencesUrl + "/" + missingId + "/severity", json("severity", "CRITICAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.divergence.severity").value("CRITICAL"))
                .andExpect(jsonPath("$.events[-1].note").value("HIGH → CRITICAL"));
        runRule();

        getAs(dev, divergencesUrl + "?severity=CRITICAL")
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(missingId));
    }

    @Test
    void comentarioEntraNoHistorico() throws Exception {
        postAs(dev, divergencesUrl + "/" + valueId + "/comments", json("note", "Falei com o time do ERP, aguardando retorno"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.events[-1].action").value("COMMENTED"))
                .andExpect(jsonPath("$.events[-1].actor.name").value("Dev"));

        postAs(dev, divergencesUrl + "/" + valueId + "/comments", json("note", "   "))
                .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------- lista, paginação e resumo

    @Test
    void paginaComCursorSemRepetirItens() throws Exception {
        String first = body(getAs(arthur, divergencesUrl + "?limit=2")
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.nextCursor").exists()));
        String cursor = JsonPath.read(first, "$.nextCursor");

        String second = body(getAs(arthur, divergencesUrl + "?limit=2&cursor=" + cursor)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.nextCursor").value(nullValue())));

        List<String> firstIds = JsonPath.read(first, "$.items[*].id");
        String lastId = JsonPath.read(second, "$.items[0].id");
        assertEquals(2, firstIds.size());
        firstIds.forEach(id -> assertNotEquals(lastId, id));

        getAs(arthur, divergencesUrl + "?cursor=adulterado").andExpect(status().isBadRequest());
    }

    @Test
    void filtrosCombinados() throws Exception {
        postAs(dev, statusUrl(valueId), json("status", "INVESTIGATING")).andExpect(status().isOk());

        getAs(dev, divergencesUrl + "?status=NEW,INVESTIGATING").andExpect(jsonPath("$.items", hasSize(3)));
        getAs(dev, divergencesUrl + "?status=INVESTIGATING").andExpect(jsonPath("$.items", hasSize(1)));
        getAs(dev, divergencesUrl + "?type=MISSING_IN_RIGHT&recordKey=2")
                .andExpect(jsonPath("$.items[0].id").value(missingId));
        getAs(dev, divergencesUrl + "?ruleId=" + ruleId + "&stillPresent=false").andExpect(jsonPath("$.items", hasSize(0)));
        getAs(dev, divergencesUrl + "?status=QUALQUER").andExpect(status().isBadRequest());
    }

    @Test
    void resumoContaAbertasPorGravidadeESemResponsavel() throws Exception {
        getAs(viewer, divergencesUrl + "/summary")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open").value(3))
                .andExpect(jsonPath("$.byStatus.NEW").value(3))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(0))
                .andExpect(jsonPath("$.openBySeverity.HIGH").value(3))
                .andExpect(jsonPath("$.openUnassigned").value(3));

        postAs(dev, statusUrl(valueId), json("status", "RESOLVED", "note", "Corrigido no ERP hoje"));
        putAs(dev, assigneeUrl(missingId), "{\"userId\": \"" + dev.userId() + "\"}");

        getAs(viewer, divergencesUrl + "/summary?ruleId=" + ruleId)
                .andExpect(jsonPath("$.open").value(2))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(1))
                .andExpect(jsonPath("$.openUnassigned").value(1))
                .andExpect(jsonPath("$.openStillPresent").value(2));
    }

    // -------------------------------------------------------------- permissões

    @Test
    void viewerLeSemValoresEMasNaoAltera() throws Exception {
        getAs(viewer, divergencesUrl + "/" + valueId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.divergence.valuesHidden").value(true))
                .andExpect(jsonPath("$.divergence.leftValue").value(nullValue()))
                .andExpect(jsonPath("$.events", hasSize(1)));

        postAs(viewer, statusUrl(valueId), json("status", "INVESTIGATING")).andExpect(status().isForbidden());
        putAs(viewer, assigneeUrl(valueId), "{\"userId\": null}").andExpect(status().isForbidden());
        postAs(viewer, divergencesUrl + "/" + valueId + "/comments", json("note", "oi")).andExpect(status().isForbidden());

        getAs(dev, divergencesUrl + "/" + valueId)
                .andExpect(jsonPath("$.divergence.leftValue").value("10,00"))
                .andExpect(jsonPath("$.divergence.valuesHidden").value(false));
    }

    @Test
    void outraOrganizacaoEOutroProjetoNaoEnxergam() throws Exception {
        Account intrusa = register("Intrusa");
        getAs(intrusa, divergencesUrl + "/" + valueId).andExpect(status().isNotFound());
        postAs(intrusa, statusUrl(valueId), json("status", "IGNORED", "note", "tentando esconder o problema"))
                .andExpect(status().isNotFound());

        // Mesmo dono, OUTRO projeto: o id existe, mas não é deste projeto.
        String otherProjectUrl = projectsUrl(arthur.organizationId()) + "/" + createProject(arthur, "Outro");
        getAs(arthur, otherProjectUrl + "/divergences/" + valueId).andExpect(status().isNotFound());
        getAs(arthur, otherProjectUrl + "/divergences").andExpect(jsonPath("$.items", hasSize(0)));

        // Nada mudou na divergência original.
        getAs(arthur, divergencesUrl + "/" + valueId)
                .andExpect(jsonPath("$.divergence.status").value("NEW"))
                .andExpect(jsonPath("$.events[*].action").value(not(contains("STATUS_CHANGED"))));
    }

    // ----------------------------------------------------------------- apoio

    private void runRule() throws Exception {
        postAs(arthur, projectUrl + "/integrity-rules/" + ruleId + "/run", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
    }

    private String statusUrl(String id) {
        return divergencesUrl + "/" + id + "/status";
    }

    private String assigneeUrl(String id) {
        return divergencesUrl + "/" + id + "/assignee";
    }

    private static String idOf(String listJson, String type) {
        List<String> ids = JsonPath.read(listJson, "$.items[?(@.type == '" + type + "')].id");
        assertEquals(1, ids.size(), "esperava 1 divergência do tipo " + type);
        return ids.getFirst();
    }

    private String uploadCsv(String name, String content, String environmentId) throws Exception {
        String response = body(mvc.perform(multipart(projectUrl + "/data-sources/csv")
                        .file(new MockMultipartFile("file", name + ".csv", "text/csv",
                                content.getBytes(StandardCharsets.UTF_8)))
                        .param("name", name)
                        .param("environmentId", environmentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + arthur.accessToken()))
                .andExpect(status().isCreated()));
        return JsonPath.read(response, "$.id");
    }
}
