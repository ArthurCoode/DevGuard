package com.devguard.event.ingest;

import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "devguard.ingest.rate-limit.per-minute=3")
class IngestRateLimitIntegrationTest extends IntegrationTest {

    @Test
    void passaDoLimiteDa429ComRetryAfterSemGravarNada() throws Exception {
        Account arthur = register("Arthur");
        String projectUrl = projectsUrl(arthur.organizationId()) + "/" + createProject(arthur, "Loja");
        String key = createApiKey(arthur, projectUrl);
        String other = createApiKey(arthur, projectUrl);

        for (int i = 0; i < 3; i++) {
            ingest(key, event("e" + i)).andExpect(status().isAccepted());
        }
        ingest(key, event("e3"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "20"))
                .andExpect(jsonPath("$.title").value("Muitas requisições"));

        UUID projectId = UUID.fromString(projectUrl.substring(projectUrl.lastIndexOf('/') + 1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM events WHERE project_id = ?", Long.class, projectId))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rejected_events WHERE project_id = ?", Long.class, projectId))
                .isZero();

        ingest(other, event("x1")).andExpect(status().isAccepted());
    }

    private static String event(String id) {
        return """
                {"eventId": "%s", "name": "order.created", "source": "loja", "environment": "production",
                 "correlationId": "pedido-%s", "status": "success", "occurredAt": "%s"}
                """.formatted(id, id, Instant.now());
    }
}
