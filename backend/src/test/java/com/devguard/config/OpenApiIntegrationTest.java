package com.devguard.config;

import com.devguard.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.hasKey;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OpenApiIntegrationTest extends IntegrationTest {

    @Test
    void documentacaoEPublicaEListaAsRotas() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("DevGuard API"))
                .andExpect(jsonPath("$.paths", hasKey("/api/auth/login")))
                .andExpect(jsonPath("$.paths", hasKey("/api/ingest/events")))
                .andExpect(jsonPath("$.paths['/api/ingest/events'].post.security[0]", hasKey("apiKey")))
                .andExpect(jsonPath("$.components.securitySchemes", hasKey("bearer")));
    }

    @Test
    void telaDoSwaggerAbreSemLogin() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
