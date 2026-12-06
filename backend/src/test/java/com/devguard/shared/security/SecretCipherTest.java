package com.devguard.shared.security;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String OTHER_KEY = Base64.getEncoder().encodeToString("outra-chave-de-32-bytes-123456!!".getBytes());

    private final SecretCipher cipher = new SecretCipher(KEY);

    @Test
    void cifraEDecifraDeVolta() {
        String stored = cipher.encrypt("s3nh@-do-banco", "fonte-1");

        assertTrue(stored.startsWith("v1:"));
        assertFalse(stored.contains("s3nh@"), "o texto puro não pode aparecer no valor guardado");
        assertEquals("s3nh@-do-banco", cipher.decrypt(stored, "fonte-1"));
    }

    @Test
    void mesmaSenhaGeraTextosDiferentes() {
        // IV aleatório: ninguém descobre que duas fontes usam a mesma senha.
        assertNotEquals(cipher.encrypt("igual", "fonte-1"), cipher.encrypt("igual", "fonte-1"));
    }

    @Test
    void segredoCopiadoParaOutroRegistroNaoAbre() {
        String stored = cipher.encrypt("s3nh@", "fonte-1");
        assertThrows(IllegalStateException.class, () -> cipher.decrypt(stored, "fonte-2"));
    }

    @Test
    void adulteracaoEDetectada() {
        String stored = cipher.encrypt("s3nh@", "fonte-1");
        byte[] bytes = Base64.getDecoder().decode(stored.substring(3));
        bytes[bytes.length - 1] ^= 1; // troca UM bit
        String tampered = "v1:" + Base64.getEncoder().encodeToString(bytes);

        assertThrows(IllegalStateException.class, () -> cipher.decrypt(tampered, "fonte-1"));
    }

    @Test
    void chaveErradaNaoAbre() {
        String stored = cipher.encrypt("s3nh@", "fonte-1");
        SecretCipher other = new SecretCipher(OTHER_KEY);
        assertThrows(IllegalStateException.class, () -> other.decrypt(stored, "fonte-1"));
    }

    @Test
    void chaveDeTamanhoErradoFalhaAoSubir() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThrows(IllegalStateException.class, () -> new SecretCipher(shortKey));
        assertThrows(IllegalStateException.class, () -> new SecretCipher("isto não é base64!"));
    }

    @Test
    void formatoDesconhecidoERecusado() {
        assertThrows(IllegalArgumentException.class, () -> cipher.decrypt("senha-em-texto-puro", "fonte-1"));
    }
}
