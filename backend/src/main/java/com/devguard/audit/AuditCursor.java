package com.devguard.audit;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Cursor do histórico de auditoria: (created_at, id), o mesmo padrão do
 * EventCursor e do IncidentCursor (ver a explicação lá: cursor x OFFSET).
 *
 * Por que o id junto? Várias ações podem ter o MESMO created_at (now() é o
 * início da transação: um cadastro grava "usuário criado" e "organização
 * criada" no mesmo instante). Só com a data, a página seguinte pularia ou
 * repetiria registros; com (data, id) a ordem é total e estável.
 */
public record AuditCursor(Instant createdAt, UUID id) {

    public String encode() {
        String raw = createdAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Optional<AuditCursor> decode(String encoded) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            int separator = raw.indexOf('|');
            if (separator < 0) {
                return Optional.empty();
            }
            return Optional.of(new AuditCursor(Instant.parse(raw.substring(0, separator)),
                    UUID.fromString(raw.substring(separator + 1))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
