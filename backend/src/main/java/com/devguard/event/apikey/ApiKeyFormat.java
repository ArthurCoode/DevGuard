package com.devguard.event.apikey;

import com.devguard.shared.security.SecureTokens;

/**
 * Formato das chaves: "dg_" + 43 caracteres aleatórios.
 *
 * O prefixo fixo "dg_" não é enfeite: ferramentas de varredura de segredos
 * (como o secret scanning do GitHub) reconhecem chaves pelo prefixo. Se
 * alguém commitar uma chave por engano, ela pode ser detectada e revogada.
 * Stripe ("sk_live_"), GitHub ("ghp_") e Slack ("xoxb-") fazem o mesmo.
 */
public final class ApiKeyFormat {

    static final String PREFIX = "dg_";
    static final int DISPLAY_PREFIX_LENGTH = 11; // "dg_" + 8 caracteres

    private ApiKeyFormat() {
    }

    public static String generate() {
        return PREFIX + SecureTokens.generate();
    }

    /** Checagem barata antes de ir ao banco: descarta lixo óbvio sem consulta. */
    public static boolean looksValid(String rawKey) {
        return rawKey != null && rawKey.startsWith(PREFIX) && rawKey.length() == PREFIX.length() + 43;
    }

    /** O que mostramos na tela: "dg_3fA9kQ2x" — suficiente para reconhecer, inútil para usar. */
    public static String displayPrefix(String rawKey) {
        return rawKey.substring(0, DISPLAY_PREFIX_LENGTH);
    }
}
