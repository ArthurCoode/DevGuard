package com.devguard.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Tudo é fechado por padrão; só o que está listado aqui é público.
 * STATELESS se refere à sessão HTTP do servidor: as sessões da DevGuard ficam no banco.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // Sem cookie de sessão, a proteção CSRF não se aplica.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/register", "/api/auth/login", "/api/auth/refresh").permitAll()
                        // Recuperação de conta: a credencial destas rotas é o token de uso único enviado por e-mail.
                        .requestMatchers(HttpMethod.POST, "/api/auth/password/forgot",
                                "/api/auth/password/reset", "/api/auth/email/verify").permitAll()
                        // Ingestão: autenticada por chave de API no EventIngestionService, não por JWT.
                        .requestMatchers(HttpMethod.POST, "/api/ingest/events").permitAll()
                        // /error aberto: senão um erro 500 viraria um 401 enganoso.
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));

        return http.build();
    }

    /** O prefixo {bcrypt} permite trocar de algoritmo sem invalidar as senhas antigas. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
