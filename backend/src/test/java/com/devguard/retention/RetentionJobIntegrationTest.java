package com.devguard.retention;

import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RetentionJobIntegrationTest extends IntegrationTest {

    @Autowired
    private RetentionJob job;

    @Test
    void apagaOperacoesInteirasEDadosVencidosEMantemORecente() throws Exception {
        Account arthur = register("Arthur");
        String projectUrl = projectsUrl(arthur.organizationId()) + "/" + createProject(arthur, "Loja");
        UUID projectId = UUID.fromString(projectUrl.substring(projectUrl.lastIndexOf('/') + 1));
        String key = createApiKey(arthur, projectUrl);
        Instant old = Instant.now().minus(100, ChronoUnit.DAYS);

        ingest(key, event("a1", "pedido-velho", old)).andExpect(status().isAccepted());
        ingest(key, event("a2", "pedido-velho", old.plusSeconds(60))).andExpect(status().isAccepted());
        ingest(key, event("b1", "pedido-novo", Instant.now())).andExpect(status().isAccepted());
        ingest(key, event("c1", null, Instant.now())).andExpect(status().isAccepted());
        ingest(key, event("c2", null, Instant.now())).andExpect(status().isAccepted());
        ingest(key, "{\"eventId\": \"quebrado\"}").andExpect(status().isBadRequest());
        // Chegaram "há 100 dias": o job olha a data de chegada desses.
        jdbc.update("UPDATE events SET received_at = now() - interval '100 days' WHERE project_id = ? AND external_id = 'c1'",
                projectId);
        jdbc.update("UPDATE rejected_events SET received_at = now() - interval '40 days' WHERE project_id = ?", projectId);
        jdbc.update("UPDATE sessions SET expires_at = now() - interval '31 days' WHERE user_id = ?", arthur.userId());

        Map<String, Integer> removed = job.runOnce(Instant.now());

        assertThat(removed.get("operations")).isGreaterThanOrEqualTo(1);
        assertThat(ids("SELECT correlation_id FROM operations WHERE project_id = ?", projectId))
                .containsExactly("pedido-novo");
        assertThat(ids("SELECT external_id FROM events WHERE project_id = ? ORDER BY external_id", projectId))
                .containsExactly("b1", "c2");
        assertThat(count("SELECT count(*) FROM rejected_events WHERE project_id = ?", projectId)).isZero();
        assertThat(count("SELECT count(*) FROM sessions WHERE user_id = ?", arthur.userId())).isZero();

        // Rodar de novo não acha mais nada deste projeto.
        job.runOnce(Instant.now());
        assertThat(count("SELECT count(*) FROM events WHERE project_id = ?", projectId)).isEqualTo(2);
    }

    private java.util.List<String> ids(String sql, UUID projectId) {
        return jdbc.queryForList(sql, String.class, projectId);
    }

    private long count(String sql, Object arg) {
        return jdbc.queryForObject(sql, Long.class, arg);
    }

    private static String event(String id, String correlationId, Instant at) {
        return """
                {"eventId": "%s", "name": "order.created", "source": "loja", "environment": "production",
                 %s"status": "success", "occurredAt": "%s"}
                """.formatted(id, correlationId == null ? "" : "\"correlationId\": \"" + correlationId + "\", ", at);
    }
}
