package com.devguard.config;

import com.devguard.auth.SessionActiveValidator;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Usamos o suporte OFICIAL do Spring Security a JWT (baseado na biblioteca
 * Nimbus) em vez de uma lib de terceiros como jjwt. Assim a validação do
 * token (assinatura, expiração, emissor) é feita pelo próprio framework.
 *
 * HS256 = assinatura com uma chave secreta compartilhada. É o suficiente
 * enquanto só a própria API emite e valida tokens. Se um dia outros serviços
 * precisarem validar, migramos para RS256 (par de chaves pública/privada).
 */
@Configuration
public class JwtConfig {

    private final JwtProperties properties;

    public JwtConfig(JwtProperties properties) {
        this.properties = properties;
    }

    private SecretKey secretKey() {
        return new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(secretKey()));
    }

    /**
     * Validações aplicadas a todo token recebido, em ordem:
     * 1. padrão: assinatura, expiração ("exp") e emissor ("iss" = devguard);
     * 2. nossa: a sessão ("sid") ainda está ativa no banco.
     */
    @Bean
    public JwtDecoder jwtDecoder(SessionActiveValidator sessionActiveValidator) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey())
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.issuer()),
                sessionActiveValidator));
        return decoder;
    }
}
