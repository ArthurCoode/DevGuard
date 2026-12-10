package com.devguard.event.query;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Cursor e não OFFSET: OFFSET grande lê e descarta linhas, e eventos novos empurram a lista (itens repetidos).
 * (received_at, id): o id desempata eventos recebidos no mesmo instante. Base64 para o cliente tratar como opaco.
 */
public record EventCursor(Instant receivedAt, UUID id) {

    public String encode() {
        String raw = receivedAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** Cursor inválido vira Optional vazio (400), nunca 500. */
    public static Optional<EventCursor> decode(String encoded) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            int separator = raw.indexOf('|');
            if (separator < 0) {
                return Optional.empty();
            }
            return Optional.of(new EventCursor(
                    Instant.parse(raw.substring(0, separator)),
                    UUID.fromString(raw.substring(separator + 1))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
