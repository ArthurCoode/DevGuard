package com.devguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Lê o bloco "devguard.jwt" do application.yaml para um objeto tipado.
 * Vantagem sobre @Value("${...}") espalhado: configuração agrupada,
 * validada na inicialização e fácil de injetar.
 */
@ConfigurationProperties(prefix = "devguard.jwt")
public record JwtProperties(
        String issuer,
        String secret,
        Duration accessTokenTtl
) {
    public JwtProperties {
        // HS256 exige chave de pelo menos 256 bits (32 bytes). Falhar cedo,
        // na inicialização, é melhor do que descobrir em produção.
        if (secret == null || secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("devguard.jwt.secret precisa ter pelo menos 32 bytes");
        }
    }
}
