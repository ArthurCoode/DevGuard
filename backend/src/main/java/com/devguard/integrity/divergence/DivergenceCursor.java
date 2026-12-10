package com.devguard.integrity.divergence;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * last_seen_at muda a cada execução: se o motor rodar durante a paginação, uma divergência pode subir
 * para o topo e sumir das páginas seguintes. Aceitável numa tela de triagem; um relatório usaria first_seen_at.
 */
public record DivergenceCursor(Instant lastSeenAt, UUID id) {

    public String encode() {
        String raw = lastSeenAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Optional<DivergenceCursor> decode(String encoded) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            int separator = raw.indexOf('|');
            if (separator < 0) {
                return Optional.empty();
            }
            return Optional.of(new DivergenceCursor(Instant.parse(raw.substring(0, separator)),
                    UUID.fromString(raw.substring(separator + 1))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
