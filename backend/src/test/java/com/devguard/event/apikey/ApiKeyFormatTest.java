package com.devguard.event.apikey;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiKeyFormatTest {

    @Test
    void chaveGeradaTemPrefixoETamanhoFixo() {
        String key = ApiKeyFormat.generate();
        assertTrue(key.startsWith("dg_"));
        assertEquals(46, key.length());
        assertTrue(ApiKeyFormat.looksValid(key));
    }

    @Test
    void prefixoDeExibicaoNaoRevelaAChave() {
        String key = ApiKeyFormat.generate();
        String prefix = ApiKeyFormat.displayPrefix(key);
        assertEquals(11, prefix.length());
        assertTrue(key.startsWith(prefix));
    }

    @Test
    void lixoObvioEhDescartadoSemIrAoBanco() {
        assertFalse(ApiKeyFormat.looksValid(null));
        assertFalse(ApiKeyFormat.looksValid("Bearer abc"));
        assertFalse(ApiKeyFormat.looksValid("dg_curta"));
    }
}
