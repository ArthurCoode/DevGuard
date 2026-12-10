package com.devguard.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Dois jeitos de autenticar: o painel usa JWT (Bearer) e a ingestão usa a chave do projeto (X-API-Key).
 * O JWT vale como padrão; a rota de ingestão declara o próprio esquema no controller.
 */
@Configuration
public class OpenApiConfig {

    public static final String BEARER = "bearer";
    public static final String API_KEY = "apiKey";

    @Bean
    public OpenAPI devguardOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("DevGuard API")
                        .version("v1")
                        .description("""
                                Confiabilidade de software: eventos e operações, alertas, incidentes, \
                                conferência de dados e análise de mudanças.

                                Para testar aqui: faça login em POST /api/auth/login, copie o accessToken \
                                e use o botão Authorize."""))
                .components(new Components()
                        .addSecuritySchemes(BEARER, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))
                        .addSecuritySchemes(API_KEY, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-API-Key")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
