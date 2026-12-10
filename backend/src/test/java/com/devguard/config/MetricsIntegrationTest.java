package com.devguard.config;

import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Nos testes o Spring Boot desliga a exportação de métricas; esta anotação liga de volta. */
@AutoConfigureMetrics
class MetricsIntegrationTest extends IntegrationTest {

    @Test
    void prometheusMostraAsMetricasDaIngestaoEOHealthTemProbes() throws Exception {
        Account arthur = register("Arthur");
        String key = createApiKey(arthur, projectsUrl(arthur.organizationId()) + "/" + createProject(arthur, "Loja"));
        ingest(key, """
                {"eventId": "m1", "name": "order.created", "source": "loja", "environment": "production",
                 "status": "success", "occurredAt": "%s"}
                """.formatted(Instant.now())).andExpect(status().isAccepted());
        ingest(key, "{}").andExpect(status().isBadRequest());

        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("devguard_ingest_events_total")))
                .andExpect(content().string(containsString("result=\"accepted\"")))
                .andExpect(content().string(containsString("result=\"rejected\"")))
                .andExpect(content().string(containsString("application=\"devguard-api\"")));
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }
}
