package com.devguard.event.query;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Cursor da paginação de eventos: "continue depois DESTE evento".
 *
 * POR QUE CURSOR E NÃO "page=3&size=50" (OFFSET)?
 *  1. Desempenho: OFFSET 100000 obriga o banco a ler e descartar 100 mil
 *     linhas. Com cursor, o banco vai direto ao ponto pelo índice — a página
 *     1000 custa o mesmo que a página 1.
 *  2. Consistência: eventos chegam o tempo todo. Com OFFSET, um evento novo
 *     "empurra" a lista e o usuário vê itens repetidos ao avançar a página.
 *     O cursor aponta para um evento específico, então isso não acontece.
 *
 * O cursor é (received_at, id): received_at ordena, e o id desempata eventos
 * recebidos no mesmo microssegundo. Codificado em Base64 para o cliente
 * tratá-lo como um valor opaco, sem depender do formato interno.
 */
public record EventCursor(Instant receivedAt, UUID id) {

    public String encode() {
        String raw = receivedAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** Cursor inválido (adulterado ou de outra versão) vira Optional vazio, nunca exceção 500. */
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
