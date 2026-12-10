package com.devguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "devguard.jwt")
public record JwtProperties(
        String issuer,
        String secret,
        Duration accessTokenTtl
) {
    public JwtProperties {
        // HS256 exige chave de pelo menos 32 bytes: falha na inicialização, não em produção.
        if (secret == null || secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("devguard.jwt.secret precisa ter pelo menos 32 bytes");
        }
    }
}
