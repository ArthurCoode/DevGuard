package com.devguard;

import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

// Mesmas propriedades da IntegrationTest: o Spring reaproveita o mesmo contexto (e o mesmo container).
@SpringBootTest(properties = {
        IntegrationTest.DISABLE_SEQUENCES_JOB,
        IntegrationTest.DISABLE_ALERTS_JOB,
        IntegrationTest.DISABLE_INTEGRITY_JOB,
        IntegrationTest.DISABLE_ALERT_EMAILS,
        IntegrationTest.ALLOW_LOCAL_DATA_SOURCES
})
@Import(TestcontainersConfiguration.class)
class BackendApplicationTests {

    @Test
    void contextLoads() {
    }
}
