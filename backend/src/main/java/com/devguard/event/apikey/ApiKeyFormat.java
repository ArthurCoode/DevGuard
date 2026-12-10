package com.devguard.event.apikey;

import com.devguard.shared.security.SecureTokens;

/** Prefixo fixo "dg_": scanners de segredos (como o do GitHub) reconhecem a chave se ela for commitada por engano. */
public final class ApiKeyFormat {

    static final String PREFIX = "dg_";
    static final int DISPLAY_PREFIX_LENGTH = 11; // "dg_" + 8 caracteres

    private ApiKeyFormat() {
    }

    public static String generate() {
        return PREFIX + SecureTokens.generate();
    }

    public static boolean looksValid(String rawKey) {
        return rawKey != null && rawKey.startsWith(PREFIX) && rawKey.length() == PREFIX.length() + 43;
    }

    public static String displayPrefix(String rawKey) {
        return rawKey.substring(0, DISPLAY_PREFIX_LENGTH);
    }
}
