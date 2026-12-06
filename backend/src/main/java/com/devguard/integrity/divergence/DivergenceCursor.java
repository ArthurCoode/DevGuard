package com.devguard.integrity.divergence;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Cursor da lista de divergências: (last_seen_at, id), o mesmo padrão do
 * EventCursor (ver a explicação lá: cursor x OFFSET).
 *
 * Detalhe novo aqui: last_seen_at MUDA a cada execução da regra. Se o motor
 * rodar enquanto alguém pagina, uma divergência pode "subir" para o topo e
 * não aparecer nas páginas seguintes. Para uma tela de triagem isso é
 * aceitável (ela reaparece no topo ao recarregar); um relatório que exige
 * consistência total usaria first_seen_at, que nunca muda.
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
