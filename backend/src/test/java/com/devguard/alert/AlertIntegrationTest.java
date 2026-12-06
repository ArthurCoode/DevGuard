package com.devguard.alert;

import com.devguard.alert.AlertStateChanged.Transition;
import com.devguard.event.sequence.SequenceEvaluationJob;
import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Alertas ponta a ponta (spec 6.7): cria a regra, provoca o problema, roda o
 * job e confere o ciclo de vida OPEN -> RESOLVED.
 *
 * Para "voltar no tempo" sem sleep, os testes envelhecem os dados direto no
 * banco (received_at, created_at). É o mesmo truque dos testes de sequência.
 *
 * @RecordApplicationEvents grava os eventos internos publicados durante o
 * teste: assim conferimos QUANDO uma notificação seria enviada (só nas
 * transições), sem precisar de servidor de e-mail.
 */
@RecordApplicationEvents
class AlertIntegrationTest extends IntegrationTest {

    @Autowired
    private AlertEvaluationJob alertJob;

    @Autowired
    private SequenceEvaluationJob sequenceJob;

    @Autowired
    private AlertEmailNotifier notifier;

    @Autowired
    private ApplicationEvents applicationEvents;

    private Account arthur;
    private UUID projectId;
    private String projectUrl;
    private String apiKey;
    private int eventCounter;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        projectId = createProject(arthur, "Loja");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + projectId;
        apiKey = createApiKey(arthur, projectUrl);
    }

    // ------------------------------------------------------------ ciclo de vida

    @Test
    void picoDeFalhasAbreAlertaEResolveQuandoPassa() throws Exception {
        createRule("Pico de falhas", "FAILURE_SPIKE", 3, 10);
        sendFailures(3);

        alertJob.runOnce();
        alerts("open")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].ruleName").value("Pico de falhas"))
                .andExpect(jsonPath("$[0].title").value("3 eventos com falha em Loja nos últimos 10 minutos"))
                .andExpect(jsonPath("$[0].details.value").value(3));

        // As falhas "saem" da janela de 10 minutos.
        jdbc.update("UPDATE events SET received_at = now() - interval '1 hour' WHERE project_id = ?", projectId);
        alertJob.runOnce();

        alerts("open").andExpect(jsonPath("$", hasSize(0)));
        alerts("resolved")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].resolvedAt").exists());
        assertThat(transitions()).containsExactly(Transition.OPENED, Transition.RESOLVED);
    }

    @Test
    void abaixoDoLimiarNaoAbreAlerta() throws Exception {
        createRule("Pico de falhas", "FAILURE_SPIKE", 3, 10);
        sendFailures(2);

        alertJob.runOnce();

        alerts(null).andExpect(jsonPath("$", hasSize(0)));
        assertThat(transitions()).isEmpty();
    }

    /** O coração da deduplicação: o problema continua, mas existe UM alerta e UMA notificação. */
    @Test
    void problemaContinuandoNaoDuplicaAlertaNemNotificacao() throws Exception {
        createRule("Pico de falhas", "FAILURE_SPIKE", 1, 10);
        sendFailures(1);

        alertJob.runOnce();
        alertJob.runOnce();
        alertJob.runOnce();

        alerts("open")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].occurrenceCount").value(3));
        assertThat(transitions()).containsExactly(Transition.OPENED);
    }

    /** Resolveu e o problema voltou: é um alerta NOVO (o antigo fica no histórico). */
    @Test
    void problemaQueVoltaAbreNovoAlerta() throws Exception {
        createRule("Pico de falhas", "FAILURE_SPIKE", 1, 10);
        sendFailures(1);
        alertJob.runOnce();
        jdbc.update("UPDATE events SET received_at = now() - interval '1 hour' WHERE project_id = ?", projectId);
        alertJob.runOnce();

        sendFailures(1);
        alertJob.runOnce();

        alerts("open").andExpect(jsonPath("$", hasSize(1)));
        alerts("resolved").andExpect(jsonPath("$", hasSize(1)));
        assertThat(transitions()).containsExactly(Transition.OPENED, Transition.RESOLVED, Transition.OPENED);
    }

    // --------------------------------------------------------- tipos de regra

    @Test
    void eventosRejeitadosAbremAlerta() throws Exception {
        createRule("Integração quebrada", "REJECTED_EVENTS", 2, 15);
        ingest(apiKey, "{\"eventId\": \"r1\"}").andExpect(status().isBadRequest());
        ingest(apiKey, "{\"eventId\": \"r2\"}").andExpect(status().isBadRequest());

        alertJob.runOnce();

        alerts("open")
                .andExpect(jsonPath("$[0].type").value("REJECTED_EVENTS"))
                .andExpect(jsonPath("$[0].title").value(startsWith("2 eventos rejeitados")));
    }

    /** O caso de negócio da DevGuard: a venda parou e alguém precisa saber. */
    @Test
    void operacaoParadaAbreAlertaComExemplos() throws Exception {
        postAs(arthur, projectUrl + "/sequences", """
                {"name": "Venda", "steps": [
                  {"event": "order.created"},
                  {"event": "payment.approved", "withinSeconds": 60}
                ]}
                """).andExpect(status().isCreated());
        createRule("Vendas paradas", "OPERATIONS_STALLED", 1, 30);

        Instant tenMinutesAgo = Instant.now().minus(10, ChronoUnit.MINUTES);
        ingest(apiKey, eventJson("s1", "order.created", "venda-42", "success", tenMinutesAgo))
                .andExpect(status().isAccepted());
        while (sequenceJob.runOnce() > 0) {
            // avalia a sequência: a venda-42 fica STALLED (pagamento não veio em 60 s)
        }

        alertJob.runOnce();

        alerts("open")
                .andExpect(jsonPath("$[0].title").value("1 operação parada em Loja nos últimos 30 minutos"))
                .andExpect(jsonPath("$[0].details.sampleCorrelationIds[0]").value("venda-42"));
    }

    @Test
    void semEventosRespeitaAJanelaDeAquecimentoEDepoisDispara() throws Exception {
        String ruleId = createRule("Integração parou", "NO_EVENTS", null, 30);

        // Regra recém-criada: ainda não deu tempo de nada chegar. Não dispara.
        alertJob.runOnce();
        alerts(null).andExpect(jsonPath("$", hasSize(0)));

        // A regra "existe há 2 horas" e nenhum evento chegou nos últimos 30 min.
        jdbc.update("UPDATE alert_rules SET created_at = now() - interval '2 hours' WHERE id = ?::uuid", ruleId);
        alertJob.runOnce();
        alerts("open").andExpect(jsonPath("$[0].title").value("Nenhum evento recebido em Loja nos últimos 30 minutos"));

        // Chegou evento: resolvido.
        ingest(apiKey, eventJson("n1", "order.created", "venda-1", "success", Instant.now()))
                .andExpect(status().isAccepted());
        alertJob.runOnce();
        alerts("open").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void pausarARegraResolveOAlertaAbertoEParaDeAvaliar() throws Exception {
        String ruleId = createRule("Pico de falhas", "FAILURE_SPIKE", 1, 10);
        sendFailures(1);
        alertJob.runOnce();
        alerts("open").andExpect(jsonPath("$", hasSize(1)));

        putAs(arthur, projectUrl + "/alert-rules/" + ruleId, """
                {"name": "Pico de falhas", "threshold": 1, "windowMinutes": 10, "enabled": false}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        alertJob.runOnce();

        alerts("open").andExpect(jsonPath("$", hasSize(0)));
    }

    // ------------------------------------------------------------ validação

    @Test
    void nomeRepetidoNoProjetoRetorna409() throws Exception {
        createRule("Pico de falhas", "FAILURE_SPIKE", 1, 10);
        postAs(arthur, projectUrl + "/alert-rules", ruleJson("Pico de falhas", "REJECTED_EVENTS", 1, 10))
                .andExpect(status().isConflict());
    }

    @Test
    void janelaForaDoLimiteRetorna400() throws Exception {
        postAs(arthur, projectUrl + "/alert-rules", ruleJson("Janela gigante", "FAILURE_SPIKE", 1, 5000))
                .andExpect(status().isBadRequest());
        postAs(arthur, projectUrl + "/alert-rules", ruleJson("Limiar zero", "FAILURE_SPIKE", 0, 10))
                .andExpect(status().isBadRequest());
    }

    @Test
    void semEventosGuardaLimiarUm() throws Exception {
        postAs(arthur, projectUrl + "/alert-rules", ruleJson("Parou", "NO_EVENTS", 50, 15))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.threshold").value(1));
    }

    // ------------------------------------------------- permissões e isolamento

    @Test
    void viewerVeRegrasEAlertasMasNaoAltera() throws Exception {
        createRule("Pico de falhas", "FAILURE_SPIKE", 1, 10);
        Account maria = register("Maria");
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        getAs(maria, projectUrl + "/alert-rules").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        getAs(maria, projectUrl + "/alerts").andExpect(status().isOk());
        postAs(maria, projectUrl + "/alert-rules", ruleJson("Outra", "FAILURE_SPIKE", 1, 10))
                .andExpect(status().isForbidden());
    }

    @Test
    void developerNaoCriaRegras() throws Exception {
        Account joao = register("Joao");
        addMember(arthur.organizationId(), joao.userId(), Role.DEVELOPER);

        postAs(joao, projectUrl + "/alert-rules", ruleJson("Outra", "FAILURE_SPIKE", 1, 10))
                .andExpect(status().isForbidden());
    }

    @Test
    void outraOrganizacaoNaoVeRegrasNemAlertas() throws Exception {
        String ruleId = createRule("Pico de falhas", "FAILURE_SPIKE", 1, 10);
        Account intrusa = register("Intrusa");

        getAs(intrusa, projectUrl + "/alert-rules").andExpect(status().isNotFound());
        getAs(intrusa, projectUrl + "/alerts").andExpect(status().isNotFound());
        deleteAs(intrusa, projectUrl + "/alert-rules/" + ruleId).andExpect(status().isNotFound());

        // IDOR: a intrusa usa a PRÓPRIA organização na URL, mas o id do projeto do Arthur.
        String idorUrl = projectsUrl(intrusa.organizationId()) + "/" + projectId;
        getAs(intrusa, idorUrl + "/alerts").andExpect(status().isNotFound());
    }

    // --------------------------------------------- preferências de notificação

    @Test
    void quemDesativaEmailsDeixaDeSerDestinatario() throws Exception {
        Account maria = register("Maria");
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);
        String preferencesUrl = "/api/organizations/" + arthur.organizationId() + "/notification-preferences";

        getAs(maria, preferencesUrl).andExpect(jsonPath("$.emailAlerts").value(true));
        assertThat(notifier.recipients(arthur.organizationId()))
                .containsExactlyInAnyOrder(arthur.email(), maria.email());

        putAs(maria, preferencesUrl, "{\"emailAlerts\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailAlerts").value(false));

        assertThat(notifier.recipients(arthur.organizationId())).containsExactly(arthur.email());
    }

    @Test
    void naoMembroNaoAcessaPreferencias() throws Exception {
        Account intrusa = register("Intrusa");
        getAs(intrusa, "/api/organizations/" + arthur.organizationId() + "/notification-preferences")
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ utilidades

    private String createRule(String name, String type, Integer threshold, int windowMinutes) throws Exception {
        String response = body(postAs(arthur, projectUrl + "/alert-rules", ruleJson(name, type, threshold, windowMinutes))
                .andExpect(status().isCreated()));
        return JsonPath.read(response, "$.id");
    }

    private static String ruleJson(String name, String type, Integer threshold, int windowMinutes) {
        return """
                {"name": "%s", "type": "%s", %s "windowMinutes": %d}
                """.formatted(name, type, threshold == null ? "" : "\"threshold\": " + threshold + ",", windowMinutes);
    }

    private org.springframework.test.web.servlet.ResultActions alerts(String filter) throws Exception {
        String url = projectUrl + "/alerts" + (filter == null ? "" : "?status=" + filter);
        return getAs(arthur, url).andExpect(status().isOk());
    }

    private void sendFailures(int count) throws Exception {
        for (int i = 0; i < count; i++) {
            String id = "f" + (++eventCounter);
            ingest(apiKey, eventJson(id, "payment.failed", "pedido-" + id, "failure", Instant.now()))
                    .andExpect(status().isAccepted());
        }
    }

    private static String eventJson(String eventId, String name, String correlationId, String status,
                                    Instant occurredAt) {
        return """
                {"eventId": "%s", "name": "%s", "source": "loja", "environment": "production",
                 "correlationId": "%s", "status": "%s", %s "occurredAt": "%s"}
                """.formatted(eventId, name, correlationId, status,
                status.equals("failure") ? "\"errorMessage\": \"Cartão recusado\"," : "", occurredAt);
    }

    /**
     * Transições DESTE projeto. O banco é compartilhado pela suíte e o job avalia
     * as regras de todos os testes, então filtramos pelo projeto do teste.
     */
    private List<Transition> transitions() {
        return applicationEvents.stream(AlertStateChanged.class)
                .filter(event -> event.projectId().equals(projectId))
                .map(AlertStateChanged::transition)
                .toList();
    }
}
