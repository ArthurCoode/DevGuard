package com.devguard.organization;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Teste unitário puro: sem Spring, sem banco. Roda em milissegundos.
 */
class SlugGeneratorTest {

    @Test
    void removeAcentosEEspacos() {
        assertEquals("foco-tecnologia", SlugGenerator.slugify("Foco Tecnologia"));
        assertEquals("sao-joao-acoes", SlugGenerator.slugify("São João Ações"));
    }

    @Test
    void trocaSimbolosPorUmUnicoHifenERemoveHifensDasPontas() {
        assertEquals("acme-cia", SlugGenerator.slugify("  ACME & Cia!!  "));
    }

    @Test
    void usaPadraoQuandoNaoSobraNenhumCaractereValido() {
        assertEquals("org", SlugGenerator.slugify("@@@"));
    }

    @Test
    void limitaOTamanho() {
        String slug = SlugGenerator.slugify("a".repeat(200));
        assertTrue(slug.length() <= 60);
    }
}
