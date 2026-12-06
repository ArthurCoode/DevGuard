package com.devguard;

import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * "A aplicação sobe?" Carrega o contexto inteiro: beans, configurações,
 * conexão com o banco, migrations do Flyway e validação das entidades
 * contra o schema (ddl-auto: validate).
 */
// Mesmas propriedades da IntegrationTest: assim o Spring reaproveita o MESMO
// contexto (e o mesmo container) em vez de subir um segundo.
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
