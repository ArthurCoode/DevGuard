package com.devguard;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * "A aplicação sobe?" Carrega o contexto inteiro: beans, configurações,
 * conexão com o banco, migrations do Flyway e validação das entidades
 * contra o schema (ddl-auto: validate).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class BackendApplicationTests {

    @Test
    void contextLoads() {
    }
}
