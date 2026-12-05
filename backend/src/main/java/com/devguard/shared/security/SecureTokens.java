package com.devguard.shared.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Tokens aleatórios opacos (refresh tokens, convites, futuramente links de
 * recuperação de senha) e o hash usado para guardá-los no banco.
 *
 * Por que SHA-256 aqui e BCrypt nas senhas?
 *  - Senha é escolhida por humano (baixa entropia): precisa de hash LENTO
 *    (BCrypt) para atrasar ataques de força bruta.
 *  - Estes tokens têm 256 bits aleatórios: ninguém vai adivinhá-los por força
 *    bruta. Um hash rápido basta e permite buscar o registro pelo hash no banco
 *    (com BCrypt isso seria impossível, porque cada hash tem um "salt" diferente).
 *
 * E por que guardar o hash e não o token? Se o banco vazar, o atacante tem
 * só hashes, que não servem para nada.
 */
public final class SecureTokens {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32; // 256 bits

    private SecureTokens() {
    }

    /** Token aleatório em Base64 URL-safe (sem + / =), seguro para JSON e URLs. */
    public static String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // Toda JVM é obrigada a ter SHA-256; se faltar, é erro de ambiente.
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }
}
