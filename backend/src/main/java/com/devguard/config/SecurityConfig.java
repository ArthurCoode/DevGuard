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
 * Regra de ouro: tudo é FECHADO por padrão e só abrimos o que for
 * explicitamente público.
 *
 * Fluxo de uma requisição autenticada:
 *   cliente envia  "Authorization: Bearer <token>"
 *   -> o filtro do resource server extrai o token
 *   -> o JwtDecoder (JwtConfig) valida assinatura, expiração, emissor e sessão
 *   -> se válido, a requisição segue com o Jwt disponível no controller
 *   -> se inválido ou ausente, responde 401 antes de chegar no controller
 *
 * Obs.: "SessionCreationPolicy.STATELESS" se refere à sessão HTTP do servidor
 * (cookie JSESSIONID), que não usamos. As "sessões" da DevGuard são registros
 * no banco, controlados por nós.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // API REST stateless: sem cookie de sessão, a proteção CSRF
                // (feita para formulários com sessão) não se aplica.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/register", "/api/auth/login", "/api/auth/refresh").permitAll()
                        // Recuperação de conta: quem esqueceu a senha não tem como estar logado,
                        // e o link de confirmação de e-mail pode ser aberto em outro aparelho.
                        // A "credencial" destas rotas é o token de uso único do e-mail.
                        .requestMatchers(HttpMethod.POST, "/api/auth/password/forgot",
                                "/api/auth/password/reset", "/api/auth/email/verify").permitAll()
                        // Ingestão: sem JWT, porque quem chama são SISTEMAS. A autenticação
                        // por chave de API acontece no EventIngestionService, que é o único
                        // ponto de entrada desta rota.
                        .requestMatchers(HttpMethod.POST, "/api/ingest/events").permitAll()
                        // /error é para onde o Spring encaminha erros não tratados.
                        // Se ficar fechado, um erro 500 vira um 401 enganoso.
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated()
                )
                // Ativa a validação de "Authorization: Bearer <jwt>" usando o
                // JwtDecoder definido em JwtConfig.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));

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
