package com.devguard.change;

import com.devguard.alert.AlertEvaluationJob;
import com.devguard.change.ChangeRiskEngine.FileChange;
import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChangeAnalysisIntegrationTest extends IntegrationTest {

    private static final String REPO = "loja/checkout";

    @MockitoBean
    private GitHubClient github;

    @Autowired
    private AlertEvaluationJob alertJob;

    private Account arthur;
    private UUID projectId;
    private String projectUrl;
    private String webhookUrl;
    private String secret;
    private int delivery;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        projectId = createProject(arthur, "Checkout");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + projectId;
        String saved = body(putAs(arthur, projectUrl + "/github", """
                {"repository": "%s"}
                """.formatted(REPO)).andExpect(status().isOk()));
        secret = JsonPath.read(saved, "$.webhookSecret");
        webhookUrl = JsonPath.read(saved, "$.integration.webhookUrl");
        assertThat(webhookUrl).endsWith("/api/integrations/github/webhook/" + projectId);
    }

    // ------------------------------------------------------------------ configuração

    @Test
    void segredoApareceSoUmaVezETokenNuncaVolta() throws Exception {
        assertThat(secret).hasSizeGreaterThan(30);
        getAs(arthur, projectUrl + "/github")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.repository").value(REPO))
                .andExpect(jsonPath("$.hasAccessToken").value(false))
                .andExpect(jsonPath("$.webhookSecret").doesNotExist());

        String updated = body(putAs(arthur, projectUrl + "/github", """
                {"repository": "%s", "accessToken": "ghp_token_de_teste"}
                """.formatted(REPO)).andExpect(status().isOk()));
        assertThat(updated).doesNotContain("ghp_token_de_teste");
        assertThat((Object) JsonPath.read(updated, "$.webhookSecret")).isNull();
        assertThat((Boolean) JsonPath.read(updated, "$.integration.hasAccessToken")).isTrue();

        String stored = jdbc.queryForObject("SELECT access_token_cipher FROM github_integrations WHERE project_id = ?",
                String.class, projectId);
        assertThat(stored).doesNotContain("ghp_token_de_teste");

        String rotated = JsonPath.read(body(postAs(arthur, projectUrl + "/github/rotate-secret", "")
                .andExpect(status().isOk())), "$.webhookSecret");
        assertThat(rotated).isNotEqualTo(secret);
        webhook("ping", "{}", secret).andExpect(status().isUnauthorized());
        webhook("ping", "{}", rotated).andExpect(status().isOk());
    }

    @Test
    void soAdminConfiguraEViewerNaoVeAIntegracao() throws Exception {
        Account dev = register("Dev");
        addMember(arthur.organizationId(), dev.userId(), Role.DEVELOPER);
        getAs(dev, projectUrl + "/github").andExpect(status().isOk());
        putAs(dev, projectUrl + "/github", "{\"repository\": \"a/b\"}").andExpect(status().isForbidden());

        Account viewer = register("Viewer");
        addMember(arthur.organizationId(), viewer.userId(), Role.VIEWER);
        getAs(viewer, projectUrl + "/github").andExpect(status().isForbidden());
        getAs(viewer, projectUrl + "/pull-requests").andExpect(status().isOk());

        putAs(arthur, projectUrl + "/github", "{\"repository\": \"nao tem barra\"}").andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ webhook

    @Test
    void assinaturaErradaOuProjetoSemIntegracaoDaoAMesmaResposta() throws Exception {
        webhook("ping", "{}", "segredo-errado").andExpect(status().isUnauthorized());
        mvc.perform(post("/api/integrations/github/webhook/" + UUID.randomUUID())
                        .header("X-GitHub-Event", "ping").header("X-GitHub-Delivery", "x")
                        .header("X-Hub-Signature-256", GitHubSignature.sign("{}".getBytes(), secret))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        webhook("ping", "{}", secret).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ping"));
        getAs(arthur, projectUrl + "/github").andExpect(jsonPath("$.lastDeliveryStatus").value("ping"));
    }

    @Test
    void prAbertoEhAnalisadoPelosTotaisEReenvioNaoDuplica() throws Exception {
        String payload = prPayload(42, "opened", REPO, null, 900, 300, 60);
        String id = "entrega-fixa-" + UUID.randomUUID();
        webhookWithDelivery("pull_request", payload, secret, id)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("pull_request.opened"));
        webhookWithDelivery("pull_request", payload, secret, id)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("duplicate"));

        getAs(arthur, projectUrl + "/pull-requests")
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].number").value(42))
                .andExpect(jsonPath("$.items[0].state").value("OPEN"))
                .andExpect(jsonPath("$.items[0].riskScore").value(40))
                .andExpect(jsonPath("$.items[0].riskLevel").value("MEDIUM"));
        String prId = JsonPath.read(body(getAs(arthur, projectUrl + "/pull-requests")), "$.items[0].id");
        getAs(arthur, projectUrl + "/pull-requests/" + prId)
                .andExpect(jsonPath("$.factors[*].code").value(hasItem("FILES_UNKNOWN")))
                .andExpect(jsonPath("$.files").doesNotExist());

        webhook("pull_request", prPayload(42, "closed", REPO, Instant.now(), 900, 300, 60), secret).andExpect(status().isOk());
        getAs(arthur, projectUrl + "/pull-requests?state=MERGED").andExpect(jsonPath("$.items", hasSize(1)));
        getAs(arthur, projectUrl + "/pull-requests?state=OPEN").andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void outroRepositorioEEventoDesconhecidoSaoIgnorados() throws Exception {
        webhook("pull_request", prPayload(1, "opened", "outra/coisa", null, 1, 1, 1), secret)
                .andExpect(jsonPath("$.status").value("other_repository"));
        webhook("push", "{\"ref\": \"main\"}", secret).andExpect(jsonPath("$.status").value("ignored"));
        webhook("pull_request", "{nao é json", secret).andExpect(status().isBadRequest());
        getAs(arthur, projectUrl + "/pull-requests").andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void comTokenBuscaOsArquivosELigaOPrAoIncidente() throws Exception {
        putAs(arthur, projectUrl + "/github", """
                {"repository": "%s", "accessToken": "ghp_x"}
                """.formatted(REPO)).andExpect(status().isOk());
        when(github.pullRequestFiles(eq(REPO), anyInt(), anyString())).thenReturn(List.of(
                new FileChange("backend/src/main/resources/db/migration/V20__pedidos.sql", "added", 40, 0),
                new FileChange("backend/src/main/java/loja/payment/PaymentService.java", "modified", 120, 30)));

        Instant mergedAt = Instant.now().minus(40, ChronoUnit.MINUTES);
        webhook("pull_request", prPayload(77, "closed", REPO, mergedAt, 160, 30, 2), secret).andExpect(status().isOk());

        String level = waitForRisk(77);
        assertThat(level).isEqualTo("HIGH");
        String prId = JsonPath.read(body(getAs(arthur, projectUrl + "/pull-requests")), "$.items[0].id");
        getAs(arthur, projectUrl + "/pull-requests/" + prId)
                .andExpect(jsonPath("$.files", hasSize(2)))
                .andExpect(jsonPath("$.factors[*].code").value(hasItem("DATABASE_MIGRATION")))
                .andExpect(jsonPath("$.factors[*].code").value(hasItem("SENSITIVE_AREA")))
                .andExpect(jsonPath("$.factors[*].code").value(not(hasItem("FILES_UNKNOWN"))));

        // Falhas agora -> alerta -> incidente; o PR integrado 40 min antes vira a hipótese principal.
        String apiKey = createApiKey(arthur, projectUrl);
        postAs(arthur, projectUrl + "/alert-rules", """
                {"name": "Falhas", "type": "FAILURE_SPIKE", "threshold": 1, "windowMinutes": 30}
                """).andExpect(status().isCreated());
        ingest(apiKey, """
                {"eventId": "f1", "name": "payment.failed", "source": "loja", "environment": "production",
                 "correlationId": "pedido-1", "status": "failure", "occurredAt": "%s"}
                """.formatted(Instant.now())).andExpect(status().isAccepted());
        alertJob.runOnce();

        String incidentId = JsonPath.read(body(getAs(arthur, projectUrl + "/incidents")), "$.items[0].id");
        getAs(arthur, projectUrl + "/incidents/" + incidentId)
                .andExpect(jsonPath("$.recentChanges", hasSize(1)))
                .andExpect(jsonPath("$.recentChanges[0].number").value(77))
                .andExpect(jsonPath("$.recentChanges[0].riskLevel").value("HIGH"))
                .andExpect(jsonPath("$.diagnosis.hypotheses[*].code").value(hasItem("RECENT_CHANGE")));
        List<String> explanations = JsonPath.read(body(getAs(arthur, projectUrl + "/incidents/" + incidentId)),
                "$.diagnosis.hypotheses[?(@.code == 'RECENT_CHANGE')].explanation");
        assertThat(explanations).singleElement().asString().contains("PR #77", "risco alto");
    }

    @Test
    void outraOrganizacaoNaoVeOsPrs() throws Exception {
        webhook("pull_request", prPayload(5, "opened", REPO, null, 1, 1, 1), secret).andExpect(status().isOk());
        String prId = JsonPath.read(body(getAs(arthur, projectUrl + "/pull-requests")), "$.items[0].id");
        Account other = register("Intrusa");
        // Fora da organização é 404, não 403: não dá para descobrir que a organização existe.
        getAs(other, projectUrl + "/pull-requests").andExpect(status().isNotFound());
        String foreign = projectsUrl(other.organizationId()) + "/" + createProject(other, "X");
        getAs(other, foreign + "/pull-requests/" + prId).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ apoio

    private String waitForRisk(int number) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            List<String> levels = jdbc.queryForList(
                    "SELECT risk_level FROM pull_requests WHERE project_id = ? AND number = ? AND files IS NOT NULL",
                    String.class, projectId, number);
            if (!levels.isEmpty()) {
                return levels.getFirst();
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Os arquivos do PR #" + number + " não foram buscados em 5 s.");
    }

    private ResultActions webhook(String event, String payload, String key) throws Exception {
        return webhookWithDelivery(event, payload, key, "d-" + (++delivery) + "-" + UUID.randomUUID());
    }

    private ResultActions webhookWithDelivery(String event, String payload, String key, String deliveryId)
            throws Exception {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        return mvc.perform(post(webhookUrl.substring(webhookUrl.indexOf("/api/")))
                .header("X-GitHub-Event", event)
                .header("X-GitHub-Delivery", deliveryId)
                .header("X-Hub-Signature-256", GitHubSignature.sign(bytes, key))
                .contentType(MediaType.APPLICATION_JSON)
                .content(bytes));
    }

    private static String prPayload(int number, String action, String repository, Instant mergedAt, int additions,
                                    int deletions, int changedFiles) {
        String state = "closed".equals(action) ? "closed" : "open";
        return """
                {"action": "%s",
                 "repository": {"full_name": "%s"},
                 "pull_request": {
                   "number": %d, "title": "Ajusta o checkout", "html_url": "https://github.com/%s/pull/%d",
                   "user": {"login": "arthur"}, "state": "%s", "draft": false,
                   "base": {"ref": "main"}, "head": {"ref": "feature/x", "sha": "abc123"},
                   "additions": %d, "deletions": %d, "changed_files": %d,
                   "created_at": "%s", "merged_at": %s, "closed_at": %s
                 }}
                """.formatted(action, repository, number, repository, number, state, additions, deletions,
                changedFiles, Instant.now().minus(2, ChronoUnit.HOURS),
                mergedAt == null ? "null" : "\"" + mergedAt + "\"",
                mergedAt == null ? "null" : "\"" + mergedAt + "\"");
    }
}
