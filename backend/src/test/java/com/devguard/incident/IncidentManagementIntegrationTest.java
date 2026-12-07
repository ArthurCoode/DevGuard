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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gestão de incidentes (3.3): ciclo de vida com causa raiz, responsável,
 * gravidade travada, comentários, resumo com MTTA/MTTR, e-mail de abertura.
 * Cada teste começa com o INC-1 aberto por uma execução de integridade real.
 */
@RecordApplicationEvents
class IncidentManagementIntegrationTest extends IntegrationTest {

    private static final String CHECKOUT = """
            order_id;total_amount;payment_status
            1;10,00;paid
            2;20,00;paid
            """;
    private static final String ERP = """
            pedido_id;valor_total;status_pagamento
            1;9,00;PAGO
            """;
    private static final String ROOT_CAUSE = "Certificado TLS do ERP expirou às 14h";
    private static final String SUMMARY = "Certificado renovado e pedidos reenviados ao ERP";

    @Autowired
    private AlertEvaluationJob alertJob;

    @Autowired
    private ApplicationEvents applicationEvents;

    private Account arthur;
    private Account dev;
    private Account viewer;
    private UUID projectId;
    private String projectUrl;
    private String incidentsUrl;
    private String incidentUrl;
    private String apiKey;
    private int eventCounter;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        dev = register("Dev");
        viewer = register("Visitante");
        addMember(arthur.organizationId(), dev.userId(), Role.DEVELOPER);
        addMember(arthur.organizationId(), viewer.userId(), Role.VIEWER);

        projectId = createProject(arthur, "Loja");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + projectId;
        incidentsUrl = projectUrl + "/incidents";
        apiKey = createApiKey(arthur, projectUrl);

        List<String> production = JsonPath.read(body(getAs(arthur, projectUrl)),
                "$.environments[?(@.slug == 'production')].id");
        String checkout = uploadCsv("Checkout", CHECKOUT, production.getFirst());
        String erp = uploadCsv("ERP", ERP, production.getFirst());
        String ruleId = JsonPath.read(body(postAs(arthur, projectUrl + "/integrity-rules", """
                {"name": "Pedidos x ERP",
                 "left": {"sourceId": "%s"}, "right": {"sourceId": "%s"},
                 "key": {"left": "order_id", "right": "pedido_id"},
                 "comparisons": [{"left": "total_amount", "right": "valor_total", "type": "NUMBER"}],
                 "frequencyMinutes": 60}
                """.formatted(checkout, erp)).andExpect(status().isCreated())), "$.id");
        postAs(arthur, projectUrl + "/integrity-rules/" + ruleId + "/run", "{}").andExpect(status().isOk());

        String incidentId = JsonPath.read(body(getAs(arthur, incidentsUrl)), "$.items[0].id");
        incidentUrl = incidentsUrl + "/" + incidentId;
    }

    // ---------------------------------------------------------- ciclo de vida

    @Test
    void cicloCompletoComCausaRaizEMarcosDeTempo() throws Exception {
        postAs(dev, incidentUrl + "/status", json("status", "INVESTIGATING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.status").value("INVESTIGATING"))
                .andExpect(jsonPath("$.acknowledgedAt").value(notNullValue()));

        postAs(dev, incidentUrl + "/status", json("status", "MITIGATED", "note", "Pedidos enviados manualmente"))
                .andExpect(jsonPath("$.mitigatedAt").value(notNullValue()));

        // Resolver sem dizer a causa: recusado.
        postAs(dev, incidentUrl + "/status", json("status", "RESOLVED", "resolutionSummary", SUMMARY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("causa raiz")));

        postAs(dev, incidentUrl + "/status", json("status", "RESOLVED", "rootCause", ROOT_CAUSE,
                "resolutionSummary", SUMMARY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.status").value("RESOLVED"))
                .andExpect(jsonPath("$.incident.resolvedAt").value(notNullValue()))
                .andExpect(jsonPath("$.resolvedBy.name").value("Dev"))
                .andExpect(jsonPath("$.rootCause").value(ROOT_CAUSE))
                .andExpect(jsonPath("$.resolutionSummary").value(SUMMARY))
                .andExpect(jsonPath("$.events[-1].action").value("STATUS_CHANGED"))
                .andExpect(jsonPath("$.events[-1].note").value(SUMMARY))
                .andExpect(jsonPath("$.events[-1].actor.name").value("Dev"));

        // Reabrir limpa "resolvido por/em", mas a causa raiz escrita continua (é história).
        postAs(arthur, incidentUrl + "/status", json("status", "INVESTIGATING", "note", "Voltou a falhar"))
                .andExpect(jsonPath("$.incident.resolvedAt").value(nullValue()))
                .andExpect(jsonPath("$.resolvedBy").value(nullValue()))
                .andExpect(jsonPath("$.rootCause").value(ROOT_CAUSE));

        Integer audits = jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs WHERE action = 'incident.status_changed'
                AND target_id = (SELECT id FROM incidents WHERE project_id = ?)
                """, Integer.class, projectId);
        assertEquals(4, audits);
    }

    /** Incidente resolvido não recebe sinais: o problema que volta é um incidente NOVO. */
    @Test
    void sinalDepoisDeResolvidoAbreOutroIncidente() throws Exception {
        resolve(dev);
        failureAlert();

        getAs(arthur, incidentsUrl)
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].key").value("INC-2"))
                .andExpect(jsonPath("$.items[1].status").value("RESOLVED"));
    }

    // ------------------------------------------------- responsável e gravidade

    @Test
    void atribuiFiltraERemoveResponsavel() throws Exception {
        putAs(arthur, incidentUrl + "/assignee", "{\"userId\": \"" + dev.userId() + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.assignee.name").value("Dev"))
                .andExpect(jsonPath("$.events[-1].action").value("ASSIGNED"));

        getAs(dev, incidentsUrl + "?assignee=me").andExpect(jsonPath("$.items", hasSize(1)));
        getAs(dev, incidentsUrl + "?assignee=none").andExpect(jsonPath("$.items", hasSize(0)));

        putAs(arthur, incidentUrl + "/assignee", "{\"userId\": \"" + viewer.userId() + "\"}")
                .andExpect(status().isBadRequest());
        putAs(arthur, incidentUrl + "/assignee", "{\"userId\": \"" + register("Estranho").userId() + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("não é membro")));

        putAs(dev, incidentUrl + "/assignee", "{\"userId\": null}")
                .andExpect(jsonPath("$.incident.assignee").value(nullValue()))
                .andExpect(jsonPath("$.events[-1].action").value("UNASSIGNED"));
    }

    /** A pessoa rebaixou para MEDIUM: um sinal CRITICAL depois não sobe sozinho. */
    @Test
    void gravidadeAjustadaAMaoFicaTravada() throws Exception {
        putAs(dev, incidentUrl + "/severity", json("severity", "MEDIUM"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.severity").value("MEDIUM"))
                .andExpect(jsonPath("$.severityLocked").value(true))
                .andExpect(jsonPath("$.events[-1].note").value("HIGH → MEDIUM"));

        String noEvents = JsonPath.read(body(postAs(arthur, projectUrl + "/alert-rules", """
                {"name": "Integração parou", "type": "NO_EVENTS", "threshold": 1, "windowMinutes": 30}
                """).andExpect(status().isCreated())), "$.id");
        jdbc.update("UPDATE alert_rules SET created_at = now() - interval '2 hours' WHERE id = ?::uuid", noEvents);
        alertJob.runOnce();

        getAs(arthur, incidentUrl)
                .andExpect(jsonPath("$.incident.signalCount").value(2))
                .andExpect(jsonPath("$.incident.severity").value("MEDIUM"));
        getAs(arthur, incidentsUrl + "?severity=MEDIUM").andExpect(jsonPath("$.items", hasSize(1)));
        getAs(arthur, incidentsUrl + "?severity=CRITICAL,HIGH").andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void comentarioEntraNaLinhaDoTempo() throws Exception {
        postAs(dev, incidentUrl + "/comments", json("note", "Liguei para o suporte do ERP"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.events[-1].action").value("COMMENTED"))
                .andExpect(jsonPath("$.events[-1].note").value("Liguei para o suporte do ERP"));
        postAs(dev, incidentUrl + "/comments", json("note", "  ")).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------- resumo e métricas

    @Test
    void resumoContaAtivosEMedeTempoDeResposta() throws Exception {
        getAs(viewer, incidentsUrl + "/summary")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(1))
                .andExpect(jsonPath("$.byStatus.OPEN").value(1))
                .andExpect(jsonPath("$.activeBySeverity.HIGH").value(1))
                .andExpect(jsonPath("$.activeUnassigned").value(1))
                .andExpect(jsonPath("$.meanMinutesToResolve").value(nullValue()));

        // Simula: aberto há 90 min, assumido depois de 10, resolvido agora.
        jdbc.update("UPDATE incidents SET opened_at = now() - interval '90 minutes' WHERE project_id = ?", projectId);
        postAs(dev, incidentUrl + "/status", json("status", "INVESTIGATING")).andExpect(status().isOk());
        jdbc.update("UPDATE incidents SET acknowledged_at = opened_at + interval '10 minutes' WHERE project_id = ?",
                projectId);
        resolve(dev);

        getAs(viewer, incidentsUrl + "/summary")
                .andExpect(jsonPath("$.active").value(0))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(1))
                .andExpect(jsonPath("$.meanMinutesToAcknowledge").value(10.0))
                .andExpect(jsonPath("$.meanMinutesToResolve").value(org.hamcrest.Matchers.closeTo(90.0, 1.0)))
                .andExpect(jsonPath("$.resolvedLast30Days").value(1));
    }

    /** O e-mail é desligado nos testes, mas o EVENTO que o dispara tem de sair (uma vez). */
    @Test
    void aberturaPublicaEventoParaOEmail() {
        List<IncidentOpened> opened = applicationEvents.stream(IncidentOpened.class)
                .filter(event -> event.projectId().equals(projectId))
                .toList();
        assertEquals(1, opened.size());
        assertEquals(1, opened.getFirst().number());
    }

    // -------------------------------------------------------------- permissões

    @Test
    void viewerAcompanhaMasNaoAge() throws Exception {
        getAs(viewer, incidentUrl).andExpect(status().isOk());
        postAs(viewer, incidentUrl + "/status", json("status", "INVESTIGATING")).andExpect(status().isForbidden());
        putAs(viewer, incidentUrl + "/severity", json("severity", "LOW")).andExpect(status().isForbidden());
        postAs(viewer, incidentUrl + "/comments", json("note", "oi")).andExpect(status().isForbidden());

        Account intrusa = register("Intrusa");
        postAs(intrusa, incidentUrl + "/status", json("status", "RESOLVED", "rootCause", ROOT_CAUSE,
                "resolutionSummary", SUMMARY)).andExpect(status().isNotFound());
        getAs(arthur, incidentUrl).andExpect(jsonPath("$.incident.status").value("OPEN"));
    }

    // ------------------------------------------------------------------ apoio

    private void resolve(Account account) throws Exception {
        postAs(account, incidentUrl + "/status", json("status", "RESOLVED", "rootCause", ROOT_CAUSE,
                "resolutionSummary", SUMMARY)).andExpect(status().isOk());
    }

    private void failureAlert() throws Exception {
        postAs(arthur, projectUrl + "/alert-rules", """
                {"name": "Pico de falhas", "type": "FAILURE_SPIKE", "threshold": 1, "windowMinutes": 30}
                """).andExpect(status().isCreated());
        String id = "f" + (++eventCounter);
        ingest(apiKey, """
                {"eventId": "%s", "name": "payment.failed", "source": "loja", "environment": "production",
                 "correlationId": "pedido-%s", "status": "failure", "errorMessage": "Gateway fora do ar",
                 "occurredAt": "%s"}
                """.formatted(id, id, Instant.now())).andExpect(status().isAccepted());
        alertJob.runOnce();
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
