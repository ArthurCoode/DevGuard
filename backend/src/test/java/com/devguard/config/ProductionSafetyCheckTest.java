package com.devguard.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSafetyCheckTest {

    private static final String STRONG = "a".repeat(48);
    private static final String KEY = "outra-chave-qualquer-em-base64==";

    @Test
    void configuracaoCorretaPassa() {
        assertThat(ProductionSafetyCheck.problems(STRONG, KEY, "https://app.x.com", "https://api.x.com")).isEmpty();
    }

    @Test
    void valoresDeDesenvolvimentoEHttpBarramAPartida() {
        assertThat(ProductionSafetyCheck.problems(ProductionSafetyCheck.DEV_JWT_SECRET,
                ProductionSafetyCheck.DEV_SECRETS_KEY, "http://localhost:3090", "http://localhost:8090")).hasSize(4);
        assertThat(ProductionSafetyCheck.problems("curto", KEY, "https://a", "https://b"))
                .singleElement().asString().contains("DEVGUARD_JWT_SECRET");

        ProductionSafetyCheck check = new ProductionSafetyCheck(ProductionSafetyCheck.DEV_JWT_SECRET, KEY,
                "https://a", "https://b");
        assertThatThrownBy(check::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Configuração insegura para produção");
    }
}
