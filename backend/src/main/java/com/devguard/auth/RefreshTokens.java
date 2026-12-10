package com.devguard.auth;

import com.devguard.shared.security.SecureTokens;

/** O refresh token não é JWT: é um valor aleatório opaco, que só precisa ser impossível de adivinhar. */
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
