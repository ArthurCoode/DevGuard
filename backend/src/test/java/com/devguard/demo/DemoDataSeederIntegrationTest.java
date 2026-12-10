package com.devguard.demo;

import com.devguard.integrity.run.IntegrityVerificationJob;
import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("demo")
class DemoDataSeederIntegrationTest extends IntegrationTest {

    private static final String EMAIL = "demo-" + UUID.randomUUID() + "@test.dev";

    @DynamicPropertySource
    static void demoAccount(DynamicPropertyRegistry registry) {
        registry.add("devguard.demo.email", () -> EMAIL);
        registry.add("devguard.demo.password", () -> "demo-senha-123");
    }

    @Autowired
    private DemoDataSeeder seeder;

    @Autowired
    private IntegrityVerificationJob integrityJob;

    @Test
    void criaUmCenarioCompletoUmaVezSo() throws Exception {
        UUID projectId = jdbc.queryForObject("""
                SELECT p.id FROM projects p
                JOIN memberships m ON m.organization_id = p.organization_id
                JOIN users u ON u.id = m.user_id
                WHERE u.email = ?
                """, UUID.class, EMAIL);

        assertThat(count("SELECT count(*) FROM operations WHERE project_id = ?", projectId)).isEqualTo(30);
        assertThat(count("SELECT count(*) FROM operations WHERE project_id = ? AND sequence_status = 'STALLED'",
                projectId)).isEqualTo(3);
        assertThat(count("SELECT count(*) FROM alerts WHERE project_id = ? AND status = 'OPEN'", projectId))
                .isGreaterThanOrEqualTo(1);
        assertThat(count("SELECT count(*) FROM incidents WHERE project_id = ?", projectId)).isGreaterThanOrEqualTo(1);

        integrityJob.runOnce();
        assertThat(count("SELECT count(*) FROM divergences WHERE project_id = ?", projectId)).isEqualTo(4);

        long events = count("SELECT count(*) FROM events WHERE project_id = ?", projectId);
        seeder.run(null);
        assertThat(count("SELECT count(*) FROM events WHERE project_id = ?", projectId)).isEqualTo(events);
        assertThat(count("SELECT count(*) FROM users WHERE email = ?", EMAIL)).isEqualTo(1);

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login")
                        .contentType("application/json")
                        .content("{\"email\":\"" + EMAIL + "\",\"password\":\"demo-senha-123\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }
}
