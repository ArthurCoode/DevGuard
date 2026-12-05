package com.devguard.auth;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefreshTokensTest {

    @Test
    void tokensGeradosSaoUnicosEUrlSafe() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String token = RefreshTokens.generate();
            assertEquals(43, token.length()); // 32 bytes em Base64 sem padding
            assertFalse(token.contains("+") || token.contains("/") || token.contains("="));
            tokens.add(token);
        }
        assertEquals(1000, tokens.size());
    }

    @Test
    void hashEhDeterministicoEHexadecimalDe64Caracteres() {
        String token = RefreshTokens.generate();
        String hash = RefreshTokens.hash(token);
        assertEquals(hash, RefreshTokens.hash(token));
        assertEquals(64, hash.length());
        assertTrue(hash.matches("[0-9a-f]{64}"));
    }

    @Test
    void tokensDiferentesGeramHashesDiferentes() {
        assertFalse(RefreshTokens.hash("a").equals(RefreshTokens.hash("b")));
    }
}
