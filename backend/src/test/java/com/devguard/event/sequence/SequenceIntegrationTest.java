package com.devguard.event.sequence;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sequências esperadas ponta a ponta (spec 6.5): configura a sequência,
 * envia eventos, roda o job e confere o status das operações.
 *
 * Os eventos são enviados "no passado" (T0 = 10 minutos atrás). Assim os
 * prazos já venceram ou não no momento em que o job roda — sem sleep.
 */
class SequenceIntegrationTest extends IntegrationTest {

    /** Venda: pedido -> pagamento em até 120 s -> nota fiscal em até 300 s. */
    private static final String VENDA = """
            {"name": "Venda", "steps": [
              {"event": "order.created"},
              {"event": "payment.approved", "withinSeconds": 120},
              {"event": "erp.invoice.created", "withinSeconds": 300}
            ]}
            """;

    @Autowired
    private SequenceEvaluationJob job;

    private Account arthur;
    private String projectUrl;
    private String apiKey;
    private Instant t0;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        UUID project = createProject(arthur, "Loja Virtual");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + project;
        apiKey = createApiKey(arthur, projectUrl);
        t0 = Instant.now().minus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        postAs(arthur, projectUrl + "/sequences", VENDA).andExpect(status().isCreated());
    }

    // ------------------------------------------------------------- detecção

    @Test
    void tudoNoPrazoFicaCompleted() throws Exception {
        send("v1", "order.created", "venda-1", 0);
        send("v2", "payment.approved", "venda-1", 30);
        send("v3", "erp.invoice.created", "venda-1", 100);
        evaluate();

        operation("venda-1")
                .andExpect(jsonPath("$.items[0].sequenceName").value("Venda"))
                .andExpect(jsonPath("$.items[0].sequenceStatus").value("COMPLETED"));
    }

    /** O caso que importa: a nota fiscal nunca chegou. */
    @Test
    void etapaAusenteComPrazoVencidoFicaStalled() throws Exception {
        send("v1", "order.created", "venda-1", 0);
        send("v2", "payment.approved", "venda-1", 30);
        evaluate();

        operation("venda-1")
                .andExpect(jsonPath("$.items[0].sequenceStatus").value("STALLED"))
                .andExpect(jsonPath("$.items[0].missingStep").value("erp.invoice.created"));

        getAs(arthur, projectUrl + "/operations?sequenceStatus=STALLED")
                .andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void timelineMostraOProgressoDeCadaEtapa() throws Exception {
        send("v1", "order.created", "venda-1", 0);
        send("v2", "payment.approved", "venda-1", 30);
        evaluate();

        getAs(arthur, projectUrl + "/operations/" + operationId("venda-1"))
                .andExpect(jsonPath("$.sequence.name").value("Venda"))
                .andExpect(jsonPath("$.sequence.evaluation.status").value("STALLED"))
                .andExpect(jsonPath("$.sequence.evaluation.steps[0].state").value("DONE"))
                .andExpect(jsonPath("$.sequence.evaluation.steps[1].state").value("DONE"))
                .andExpect(jsonPath("$.sequence.evaluation.steps[2].state").value("MISSING"));
    }

    @Test
    void operacaoRecenteFicaInProgress() throws Exception {
        ingest(apiKey, eventJson("v1", "order.created", "venda-nova", Instant.now().minusSeconds(5)));
        evaluate();

        operation("venda-nova").andExpect(jsonPath("$.items[0].sequenceStatus").value("IN_PROGRESS"));
    }

    /** "Evento atrasado": tudo chegou, mas o pagamento passou do prazo de 120 s. */
    @Test
    void etapaForaDoPrazoFicaCompletedLate() throws Exception {
        send("v1", "order.created", "venda-1", 0);
        send("v2", "payment.approved", "venda-1", 200);
        send("v3", "erp.invoice.created", "venda-1", 250);
        evaluate();

        operation("venda-1").andExpect(jsonPath("$.items[0].sequenceStatus").value("COMPLETED_LATE"));
    }

    @Test
    void operacaoSemOGatilhoNaoSegueNenhumaSequencia() throws Exception {
        send("x1", "user.signed_up", "cadastro-1", 0);
        evaluate();

        operation("cadastro-1").andExpect(jsonPath("$.items[0].sequenceStatus").doesNotExist());
    }

    /** O job reavalia quando chega evento novo: a nota que faltava aparece (atrasada). */
    @Test
    void eventoQueFaltavaChegandoDepoisReavaliaAOperacao() throws Exception {
        send("v1", "order.created", "venda-1", 0);
        send("v2", "payment.approved", "venda-1", 30);
        evaluate();
        operation("venda-1").andExpect(jsonPath("$.items[0].sequenceStatus").value("STALLED"));

        send("v3", "erp.invoice.created", "venda-1", 500);
        evaluate();
        operation("venda-1").andExpect(jsonPath("$.items[0].sequenceStatus").value("COMPLETED_LATE"));
    }

    /** Mudar a sequência invalida as avaliações antigas: com prazo maior, deixa de estar parada. */
    @Test
    void editarASequenciaReavaliaAsOperacoes() throws Exception {
        send("v1", "order.created", "venda-1", 0);
        send("v2", "payment.approved", "venda-1", 30);
        evaluate();
        operation("venda-1").andExpect(jsonPath("$.items[0].sequenceStatus").value("STALLED"));

        String sequenceId = JsonPath.read(body(getAs(arthur, projectUrl + "/sequences")), "$[0].id");
        putAs(arthur, projectUrl + "/sequences/" + sequenceId, """
                {"name": "Venda", "steps": [
                  {"event": "order.created"},
                  {"event": "payment.approved", "withinSeconds": 120},
                  {"event": "erp.invoice.created", "withinSeconds": 3600}
                ]}
                """).andExpect(status().isOk());
        evaluate();

        operation("venda-1").andExpect(jsonPath("$.items[0].sequenceStatus").value("IN_PROGRESS"));
    }

    // ------------------------------------------------------------ validação

    @Test
    void sequenciaPrecisaDePeloMenosDuasEtapas() throws Exception {
        postAs(arthur, projectUrl + "/sequences", """
                {"name": "Curta", "steps": [{"event": "a.b"}]}
                """).andExpect(status().isBadRequest());
    }

    @Test
    void eventoRepetidoNaSequenciaRetorna400() throws Exception {
        postAs(arthur, projectUrl + "/sequences", """
                {"name": "Repetida", "steps": [{"event": "a.b"}, {"event": "a.b", "withinSeconds": 10}]}
                """).andExpect(status().isBadRequest());
    }

    @Test
    void doisGatilhosIguaisNoMesmoProjetoRetorna409() throws Exception {
        postAs(arthur, projectUrl + "/sequences", """
                {"name": "Outra venda", "steps": [{"event": "order.created"}, {"event": "x.y", "withinSeconds": 10}]}
                """).andExpect(status().isConflict());
    }

    // ------------------------------------------------- permissões e isolamento

    @Test
    void viewerVeSequenciasMasNaoAltera() throws Exception {
        Account maria = register("Maria");
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        getAs(maria, projectUrl + "/sequences").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        postAs(maria, projectUrl + "/sequences", """
                {"name": "Nova", "steps": [{"event": "a.b"}, {"event": "c.d", "withinSeconds": 10}]}
                """).andExpect(status().isForbidden());
    }

    @Test
    void outraOrganizacaoNaoVeSequencias() throws Exception {
        Account maria = register("Maria");
        getAs(maria, projectUrl + "/sequences").andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ utilidades

    /** Roda o job até não sobrar nada para avaliar. */
    private void evaluate() {
        while (job.runOnce() > 0) {
            // cada chamada processa um lote; repete enquanto houver trabalho
        }
    }

    private void send(String eventId, String name, String correlationId, int secondsAfterT0) throws Exception {
        ingest(apiKey, eventJson(eventId, name, correlationId, t0.plusSeconds(secondsAfterT0)))
                .andExpect(status().isAccepted());
    }

    private static String eventJson(String eventId, String name, String correlationId, Instant occurredAt) {
        return """
                {"eventId": "%s", "name": "%s", "source": "loja", "environment": "production",
                 "correlationId": "%s", "occurredAt": "%s"}
                """.formatted(eventId, name, correlationId, occurredAt);
    }

    private org.springframework.test.web.servlet.ResultActions operation(String correlationId) throws Exception {
        return getAs(arthur, projectUrl + "/operations?correlationId=" + correlationId).andExpect(status().isOk());
    }

    private String operationId(String correlationId) throws Exception {
        return JsonPath.read(body(operation(correlationId)), "$.items[0].id");
    }
}
