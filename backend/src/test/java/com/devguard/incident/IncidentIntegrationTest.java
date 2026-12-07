package com.devguard.incident;

import com.devguard.alert.AlertEvaluationJob;
import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Incidentes de ponta a ponta (Fase 3): sinais REAIS, vindos do job de
 * alertas (Fase 1) e do motor de integridade (Fase 2), sendo correlacionados.
 *
 * A regra de integridade de cada teste encontra 3 divergências HIGH
 * (valor, ausente no ERP, status) — o bastante para abrir um incidente.
 */
class IncidentIntegrationTest extends IntegrationTest {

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

    @Autowired
    private AlertEvaluationJob alertJob;

    private Account arthur;
    private UUID projectId;
    private String projectUrl;
    private String incidentsUrl;
    private String apiKey;
    private String ruleId;
    private int eventCounter;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        projectId = createProject(arthur, "Loja");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + projectId;
        incidentsUrl = projectUrl + "/incidents";
        apiKey = createApiKey(arthur, projectUrl);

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
    }

    // ------------------------------------------------------------- abertura

    @Test
    void divergenciasNovasAbremIncidenteNumerado() throws Exception {
        runRule();

        getAs(arthur, incidentsUrl)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].key").value("INC-1"))
                .andExpect(jsonPath("$.items[0].status").value("OPEN"))
                .andExpect(jsonPath("$.items[0].severity").value("HIGH"))
                .andExpect(jsonPath("$.items[0].title").value("3 registros novos que não batem em \"Pedidos x ERP\""))
                .andExpect(jsonPath("$.items[0].signalCount").value(1))
                .andExpect(jsonPath("$.items[0].activeSignals").value(1));

        getAs(arthur, incidentsUrl + "/" + firstIncidentId())
                .andExpect(jsonPath("$.signals[0].kind").value("DIVERGENCES"))
                .andExpect(jsonPath("$.signals[0].divergenceCount").value(3))
                .andExpect(jsonPath("$.signals[0].integrityRuleName").value("Pedidos x ERP"))
                .andExpect(jsonPath("$.signals[0].divergenceTypes").value(
                        containsInAnyOrder("MISSING_IN_RIGHT", "STATUS_MISMATCH", "VALUE_MISMATCH")))
                .andExpect(jsonPath("$.events[0].action").value("OPENED"))
                .andExpect(jsonPath("$.events[0].actor").value(nullValue()))
                // Só divergências, nenhum alerta: o fluxo de eventos parece normal -> falha silenciosa.
                .andExpect(jsonPath("$.diagnosis.hypotheses[*].code").value(
                        contains("SILENT_SYNC_FAILURE", "BUSINESS_RULE_MISMATCH")))
                .andExpect(jsonPath("$.diagnosis.hypotheses[0].confidence").value("MEDIUM"))
                .andExpect(jsonPath("$.diagnosis.observations[0]").value(
                        "Primeiro sintoma: 3 registros novos que não batem em \"Pedidos x ERP\"."));
    }

    /** Rodar de novo sem novidade não é sinal: o incidente não "reacende" a cada hora. */
    @Test
    void reexecutarSemNovidadeNaoGeraSinal() throws Exception {
        runRule();
        runRule();

        getAs(arthur, incidentsUrl)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].signalCount").value(1));
    }

    // ------------------------------------------------------------ correlação

    /** O coração da Fase 3: dois mundos, um problema, UM incidente. */
    @Test
    void alertaNoMesmoPeriodoEntraNoMesmoIncidente() throws Exception {
        runRule();
        createAlertRule("Pico de falhas", "FAILURE_SPIKE", 1);
        sendFailures(1);
        alertJob.runOnce();

        getAs(arthur, incidentsUrl)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].signalCount").value(2))
                .andExpect(jsonPath("$.items[0].activeSignals").value(2));
        getAs(arthur, incidentsUrl + "/" + firstIncidentId())
                .andExpect(jsonPath("$.signals[*].kind").value(contains("DIVERGENCES", "ALERT")))
                .andExpect(jsonPath("$.signals[1].alertType").value("FAILURE_SPIKE"))
                .andExpect(jsonPath("$.events[*].action").value(contains("OPENED", "SIGNAL_ATTACHED")))
                // Falhas em série + pedidos ausentes/status errados = dois mundos, mesma causa.
                .andExpect(jsonPath("$.diagnosis.hypotheses[0].code").value("DOWNSTREAM_FAILURE"))
                .andExpect(jsonPath("$.diagnosis.hypotheses[0].confidence").value("HIGH"))
                .andExpect(jsonPath("$.diagnosis.hypotheses[0].evidence", hasSize(2)))
                .andExpect(jsonPath("$.diagnosis.hypotheses[*].code").value(
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("SILENT_SYNC_FAILURE"))));
    }

    @Test
    void sinalForaDaJanelaAbreOutroIncidente() throws Exception {
        runRule();
        jdbc.update("UPDATE incidents SET last_signal_at = now() - interval '2 hours' WHERE project_id = ?", projectId);

        createAlertRule("Pico de falhas", "FAILURE_SPIKE", 1);
        sendFailures(1);
        alertJob.runOnce();

        getAs(arthur, incidentsUrl)
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].key").value("INC-2"))   // mais novo primeiro
                .andExpect(jsonPath("$.items[1].key").value("INC-1"));
    }

    /** Eventos rejeitados = MEDIUM. Sozinho, não vira incidente (fica só na tela de alertas). */
    @Test
    void sinalLeveSemIncidenteAtivoNaoAbre() throws Exception {
        createAlertRule("Integração quebrada", "REJECTED_EVENTS", 1);
        ingest(apiKey, "{\"eventId\": \"r1\"}").andExpect(status().isBadRequest());
        alertJob.runOnce();

        getAs(arthur, incidentsUrl).andExpect(jsonPath("$.items", hasSize(0)));
    }

    /** ...mas, com um incidente ativo, o mesmo sinal leve entra nele como evidência. */
    @Test
    void sinalLeveComIncidenteAtivoEntra() throws Exception {
        runRule();
        createAlertRule("Integração quebrada", "REJECTED_EVENTS", 1);
        ingest(apiKey, "{\"eventId\": \"r1\"}").andExpect(status().isBadRequest());
        alertJob.runOnce();

        getAs(arthur, incidentsUrl)
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].signalCount").value(2))
                .andExpect(jsonPath("$.items[0].severity").value("HIGH")); // MEDIUM não rebaixa
    }

    /** Nenhum evento em 30 min = integração fora do ar = CRITICAL: eleva o incidente. */
    @Test
    void sinalMaisGraveElevaAGravidade() throws Exception {
        runRule();
        String noEvents = createAlertRule("Integração parou", "NO_EVENTS", 1);
        jdbc.update("UPDATE alert_rules SET created_at = now() - interval '2 hours' WHERE id = ?::uuid", noEvents);
        alertJob.runOnce();

        getAs(arthur, incidentsUrl + "/" + firstIncidentId())
                .andExpect(jsonPath("$.incident.severity").value("CRITICAL"))
                .andExpect(jsonPath("$.events[*].action").value(contains("OPENED", "SIGNAL_ATTACHED", "SEVERITY_RAISED")));
    }

    @Test
    void mitigadoQueRecebeSinalNovoVoltaParaInvestigacao() throws Exception {
        runRule();
        jdbc.update("UPDATE incidents SET status = 'MITIGATED' WHERE project_id = ?", projectId);

        createAlertRule("Pico de falhas", "FAILURE_SPIKE", 1);
        sendFailures(1);
        alertJob.runOnce();

        getAs(arthur, incidentsUrl + "/" + firstIncidentId())
                .andExpect(jsonPath("$.incident.status").value("INVESTIGATING"))
                .andExpect(jsonPath("$.events[-1].action").value("STATUS_CHANGED"))
                .andExpect(jsonPath("$.events[-1].fromStatus").value("MITIGATED"))
                .andExpect(jsonPath("$.events[-1].toStatus").value("INVESTIGATING"));
    }

    // ------------------------------------------------------- sinais ativos

    /**
     * "Ativo" é calculado na leitura, a partir da origem: o alerta resolveu,
     * o sinal fica inativo na hora. O incidente continua aberto: quem
     * encerra é uma pessoa (com causa raiz), não o sumiço do sintoma.
     */
    @Test
    void alertaResolvidoDeixaOSinalInativoMasOIncidenteAberto() throws Exception {
        createAlertRule("Pico de falhas", "FAILURE_SPIKE", 1);
        sendFailures(1);
        alertJob.runOnce();
        getAs(arthur, incidentsUrl).andExpect(jsonPath("$.items[0].activeSignals").value(1));

        jdbc.update("UPDATE events SET received_at = now() - interval '1 hour' WHERE project_id = ?", projectId);
        alertJob.runOnce();

        getAs(arthur, incidentsUrl)
                .andExpect(jsonPath("$.items[0].status").value("OPEN"))
                .andExpect(jsonPath("$.items[0].activeSignals").value(0));
        getAs(arthur, incidentsUrl + "/" + firstIncidentId())
                .andExpect(jsonPath("$.signals[0].active").value(false))
                .andExpect(jsonPath("$.diagnosis.observations[1]").value(
                        "Todos os sinais pararam. Se a causa foi entendida, o problema pode ser encerrado."));
    }

    @Test
    void divergenciaResolvidaDeixaOSinalInativo() throws Exception {
        runRule();
        jdbc.update("UPDATE divergences SET status = 'RESOLVED' WHERE rule_id = ?::uuid", ruleId);

        getAs(arthur, incidentsUrl).andExpect(jsonPath("$.items[0].activeSignals").value(0));
    }

    // ------------------------------------------------- lista, filtros, acesso

    @Test
    void filtraPorStatusEPaginaComCursor() throws Exception {
        runRule();
        jdbc.update("UPDATE incidents SET last_signal_at = now() - interval '2 hours', status = 'RESOLVED' WHERE project_id = ?",
                projectId);
        createAlertRule("Pico de falhas", "FAILURE_SPIKE", 1);
        sendFailures(1);
        alertJob.runOnce();

        getAs(arthur, incidentsUrl + "?status=OPEN,INVESTIGATING,MITIGATED")
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].key").value("INC-2"));

        String first = body(getAs(arthur, incidentsUrl + "?limit=1").andExpect(jsonPath("$.items", hasSize(1))));
        String cursor = JsonPath.read(first, "$.nextCursor");
        getAs(arthur, incidentsUrl + "?limit=1&cursor=" + cursor)
                .andExpect(jsonPath("$.items[0].key").value("INC-1"))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
        getAs(arthur, incidentsUrl + "?cursor=adulterado").andExpect(status().isBadRequest());
    }

    @Test
    void viewerLeEOutrasOrganizacoesNaoEnxergam() throws Exception {
        runRule();
        String incidentId = firstIncidentId();

        Account viewer = register("Visitante");
        addMember(arthur.organizationId(), viewer.userId(), Role.VIEWER);
        getAs(viewer, incidentsUrl + "/" + incidentId).andExpect(status().isOk());

        Account intrusa = register("Intrusa");
        getAs(intrusa, incidentsUrl).andExpect(status().isNotFound());
        getAs(intrusa, incidentsUrl + "/" + incidentId).andExpect(status().isNotFound());

        String otherProject = projectsUrl(arthur.organizationId()) + "/" + createProject(arthur, "Outro");
        getAs(arthur, otherProject + "/incidents/" + incidentId).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ apoio

    private void runRule() throws Exception {
        postAs(arthur, projectUrl + "/integrity-rules/" + ruleId + "/run", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
    }

    private String firstIncidentId() throws Exception {
        return JsonPath.read(body(getAs(arthur, incidentsUrl)), "$.items[0].id");
    }

    private String createAlertRule(String name, String type, int threshold) throws Exception {
        return JsonPath.read(body(postAs(arthur, projectUrl + "/alert-rules", """
                {"name": "%s", "type": "%s", "threshold": %d, "windowMinutes": 30}
                """.formatted(name, type, threshold)).andExpect(status().isCreated())), "$.id");
    }

    private void sendFailures(int count) throws Exception {
        for (int i = 0; i < count; i++) {
            String id = "f" + (++eventCounter);
            ingest(apiKey, """
                    {"eventId": "%s", "name": "payment.failed", "source": "loja", "environment": "production",
                     "correlationId": "pedido-%s", "status": "failure", "errorMessage": "Gateway fora do ar",
                     "occurredAt": "%s"}
                    """.formatted(id, id, Instant.now())).andExpect(status().isAccepted());
        }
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
