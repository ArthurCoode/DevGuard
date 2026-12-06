package com.devguard.event.operation;

import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Operações e timeline (spec 6.3 e 6.4), ponta a ponta: eventos entram pela
 * ingestão e a operação é consultada pela API autenticada.
 */
class OperationIntegrationTest extends IntegrationTest {

    /** Base de tempo fixa no passado recente, para controlar os intervalos entre eventos. */
    private static final Instant T0 = Instant.now().minus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

    private Account arthur;
    private String projectUrl;
    private String operationsUrl;
    private String apiKey;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        UUID project = createProject(arthur, "Loja Virtual");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + project;
        operationsUrl = projectUrl + "/operations";
        apiKey = createApiKey(arthur, projectUrl);
    }

    @Test
    void eventosComMesmoCorrelationIdFormamUmaOperacao() throws Exception {
        send("e1", "order.created", "order-1", 0, "success");
        send("e2", "payment.requested", "order-1", 2, "success");
        send("e3", "payment.approved", "order-1", 5, "success");
        send("e4", "order.created", "order-2", 1, "success");

        getAs(arthur, operationsUrl + "?correlationId=order-1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].eventCount").value(3))
                .andExpect(jsonPath("$.items[0].status").value("OK"))
                .andExpect(jsonPath("$.items[0].lastEventName").value("payment.approved"))
                .andExpect(jsonPath("$.items[0].durationMs").value(5000));

        getAs(arthur, operationsUrl).andExpect(jsonPath("$.items", hasSize(2)));
    }

    /** Em sistemas distribuídos a ordem de CHEGADA não é a ordem dos fatos. */
    @Test
    void eventosForaDeOrdemNaoBaguncamAOperacao() throws Exception {
        send("e3", "inventory.reserved", "order-1", 9, "success");   // chega primeiro
        send("e1", "order.created", "order-1", 0, "success");
        send("e2", "payment.approved", "order-1", 4, "success");     // chega por último

        String operationId = operationId("order-1");
        getAs(arthur, operationsUrl + "?correlationId=order-1")
                .andExpect(jsonPath("$.items[0].lastEventName").value("inventory.reserved"))
                .andExpect(jsonPath("$.items[0].durationMs").value(9000));

        getAs(arthur, operationsUrl + "/" + operationId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeline.steps[0].name").value("order.created"))
                .andExpect(jsonPath("$.timeline.steps[1].name").value("payment.approved"))
                .andExpect(jsonPath("$.timeline.steps[2].name").value("inventory.reserved"))
                .andExpect(jsonPath("$.timeline.steps[1].sincePreviousMs").value(4000))
                .andExpect(jsonPath("$.timeline.steps[2].sincePreviousMs").value(5000))
                .andExpect(jsonPath("$.timeline.summary.slowestStep.to").value("inventory.reserved"));
    }

    /** Spec 6.5: reenvio não conta como etapa nova. */
    @Test
    void duplicataNaoInflaAOperacao() throws Exception {
        send("e1", "order.created", "order-1", 0, "success");
        send("e1", "order.created", "order-1", 0, "success");
        send("e1", "order.created", "order-1", 0, "success");

        getAs(arthur, operationsUrl + "?correlationId=order-1")
                .andExpect(jsonPath("$.items[0].eventCount").value(1));
    }

    @Test
    void falhaMarcaAOperacaoEPodeSerFiltrada() throws Exception {
        send("e1", "order.created", "order-ok", 0, "success");
        send("e2", "order.created", "order-falha", 0, "success");
        send("e3", "payment.approved", "order-falha", 3, "failure");

        getAs(arthur, operationsUrl + "?status=failed")
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].correlationId").value("order-falha"))
                .andExpect(jsonPath("$.items[0].failureCount").value(1));

        getAs(arthur, operationsUrl + "/" + operationId("order-falha"))
                .andExpect(jsonPath("$.timeline.summary.status").value("FAILED"))
                .andExpect(jsonPath("$.timeline.summary.firstFailure.name").value("payment.approved"))
                .andExpect(jsonPath("$.timeline.summary.firstFailure.errorMessage").value("Timeout no gateway"));
    }

    @Test
    void eventoSemCorrelationIdNaoCriaOperacao() throws Exception {
        ingest(apiKey, """
                {"eventId": "solto", "name": "heartbeat", "source": "worker", "environment": "production",
                 "occurredAt": "%s"}
                """.formatted(T0)).andExpect(status().isAccepted());

        getAs(arthur, operationsUrl).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void statusInvalidoNoFiltroRetorna400() throws Exception {
        getAs(arthur, operationsUrl + "?status=talvez").andExpect(status().isBadRequest());
    }

    @Test
    void operacaoInexistenteRetorna404() throws Exception {
        getAs(arthur, operationsUrl + "/" + UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void outraOrganizacaoNaoVeOperacoes() throws Exception {
        send("e1", "order.created", "order-1", 0, "success");
        String operationId = operationId("order-1");
        Account maria = register("Maria");

        getAs(maria, operationsUrl).andExpect(status().isNotFound());
        getAs(maria, operationsUrl + "/" + operationId).andExpect(status().isNotFound());

        String projectId = projectUrl.substring(projectUrl.lastIndexOf('/') + 1);
        String viaMaria = projectsUrl(maria.organizationId()) + "/" + projectId + "/operations";
        getAs(maria, viaMaria + "/" + operationId).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ utilidades

    /** Envia um evento que ocorreu {@code secondsAfterT0} segundos depois de T0. */
    private void send(String eventId, String name, String correlationId, int secondsAfterT0, String outcome)
            throws Exception {
        String error = outcome.equals("failure") ? ", \"errorMessage\": \"Timeout no gateway\"" : "";
        ingest(apiKey, """
                {"eventId": "%s", "name": "%s", "source": "checkout", "environment": "production",
                 "correlationId": "%s", "occurredAt": "%s", "status": "%s"%s}
                """.formatted(eventId, name, correlationId, T0.plusSeconds(secondsAfterT0), outcome, error))
                .andExpect(status().isAccepted());
    }

    private String operationId(String correlationId) throws Exception {
        String page = body(getAs(arthur, operationsUrl + "?correlationId=" + correlationId));
        return JsonPath.read(page, "$.items[0].id");
    }
}
