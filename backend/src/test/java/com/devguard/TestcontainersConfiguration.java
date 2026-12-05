package com.devguard;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Sobe um PostgreSQL DESCARTÁVEL em Docker para os testes.
 *
 * Por que não usar o banco do docker compose?
 *  - os testes ficariam dependendo de alguém ter subido o compose antes;
 *  - dados de teste se misturariam com os seus dados locais;
 *  - em um servidor de CI (GitHub Actions) não existe "o seu compose".
 *
 * Usamos a MESMA versão de produção (postgres:17). Testar com H2 ou outro
 * banco "parecido" esconderia diferenças reais: o H2 não entende JSONB nem
 * FKs compostas do jeito que o PostgreSQL entende.
 *
 * @ServiceConnection faz o Spring Boot ler a URL, usuário e senha do container
 * e configurar o DataSource sozinho — sem @DynamicPropertySource manual.
 *
 * O container é um bean: como o Spring reaproveita o contexto entre classes de
 * teste com a mesma configuração, ele sobe UMA vez para toda a suíte.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
    }
}
