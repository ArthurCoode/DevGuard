package com.devguard.auth;

import com.devguard.shared.security.SecureTokens;

/**
 * Refresh tokens. A geração e o hash moram em SecureTokens (compartilhado com
 * os convites); esta classe só dá um nome de domínio ao conceito.
 *
 * O refresh token NÃO é um JWT: é só um valor aleatório opaco. Ele não precisa
 * carregar informação, só precisa ser impossível de adivinhar.
 */
public final class RefreshTokens {

    private RefreshTokens() {
    }

    public static String generate() {
        return SecureTokens.generate();
    }

    public static String hash(String rawToken) {
        return SecureTokens.hash(rawToken);
    }
}
