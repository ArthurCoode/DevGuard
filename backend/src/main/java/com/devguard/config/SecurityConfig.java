package com.devguard.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Configuração inicial de segurança.
 *
 * Regra de ouro: tudo é FECHADO por padrão e só abrimos o que for explicitamente
 * público. Nesta etapa, o único endpoint público é o health check.
 * O login com JWT entra na próxima etapa.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // API REST stateless: não usamos cookie de sessão, então a proteção
                // CSRF (feita para formulários com sessão) não se aplica aqui.
                .csrf(csrf -> csrf.disable())
                // Nenhuma sessão HTTP é criada: cada requisição se autentica sozinha.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .anyRequest().authenticated()
                );

        return http.build();
    }

    /**
     * Codificador de senhas. O formato salvo é "{bcrypt}$2a$10$...": o prefixo
     * indica o algoritmo, o que permite trocar de algoritmo no futuro sem
     * invalidar as senhas antigas.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
