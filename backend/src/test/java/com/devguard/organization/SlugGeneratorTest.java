package com.devguard.organization;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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

    @Test
    void uniqueDevolveOSlugBaseQuandoEstaLivre() {
        assertEquals("api-pagamentos", SlugGenerator.unique("API Pagamentos", Set.of()::contains));
    }

    @Test
    void uniqueAcrescentaSufixoQuandoOSlugJaExiste() {
        Set<String> existentes = Set.of("api-pagamentos");
        String slug = SlugGenerator.unique("API Pagamentos", existentes::contains);
        assertNotEquals("api-pagamentos", slug);
        assertTrue(slug.matches("api-pagamentos-[0-9a-f]{4}"), slug);
    }
}
