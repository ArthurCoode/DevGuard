package com.devguard.incident;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Cursor da lista de incidentes: (opened_at, id), o mesmo padrão do
 * EventCursor (ver a explicação lá: cursor x OFFSET).
 *
 * opened_at nunca muda, então a paginação é estável mesmo com incidentes
 * sendo atualizados enquanto alguém navega.
 */
public record IncidentCursor(Instant openedAt, UUID id) {

    public String encode() {
        String raw = openedAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Optional<IncidentCursor> decode(String encoded) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            int separator = raw.indexOf('|');
            if (separator < 0) {
                return Optional.empty();
            }
            return Optional.of(new IncidentCursor(Instant.parse(raw.substring(0, separator)),
                    UUID.fromString(raw.substring(separator + 1))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
