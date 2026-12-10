package com.devguard.change;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Confere o cabeçalho X-Hub-Signature-256 do GitHub: "sha256=" + HMAC-SHA256(segredo, corpo cru).
 * O HMAC é calculado sobre os BYTES recebidos: reformatar o JSON antes mudaria a assinatura.
 * MessageDigest.isEqual compara em tempo constante, então medir o tempo da resposta não revela a assinatura certa.
 */
public final class GitHubSignature {

    private static final String PREFIX = "sha256=";

    private GitHubSignature() {
    }

    public static String sign(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return PREFIX + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 indisponível", e);
        }
    }

    public static boolean isValid(byte[] body, String header, String secret) {
        if (header == null || !header.startsWith(PREFIX) || secret == null || secret.isEmpty()) {
            return false;
        }
        byte[] expected = sign(body, secret).getBytes(StandardCharsets.US_ASCII);
        byte[] received = header.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, received);
    }
}
