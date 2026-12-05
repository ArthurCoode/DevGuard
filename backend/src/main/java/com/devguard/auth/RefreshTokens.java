package com.devguard.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Geração e hash de refresh tokens.
 *
 * O refresh token NÃO é um JWT: é só um valor aleatório opaco. Ele não precisa
 * carregar informação, só precisa ser impossível de adivinhar.
 *
 * Por que SHA-256 aqui e BCrypt nas senhas?
 *  - Senha é escolhida por humano (baixa entropia): precisa de hash LENTO
 *    (BCrypt) para atrasar ataques de força bruta.
 *  - Este token tem 256 bits aleatórios: ninguém vai adivinhá-lo por força
 *    bruta. Um hash rápido basta e permite buscar a sessão pelo hash no banco
 *    (com BCrypt isso seria impossível, porque cada hash tem um "salt" diferente).
 *
 * E por que guardar o hash e não o token? Se o banco vazar, o atacante tem
 * só hashes, que não servem para chamar a API.
 */
public final class RefreshTokens {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32; // 256 bits

    private RefreshTokens() {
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
