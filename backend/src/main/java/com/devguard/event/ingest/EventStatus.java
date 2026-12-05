package com.devguard.event.ingest;

import java.util.Locale;
import java.util.Optional;

/** Resultado informado pelo sistema de origem (spec 6.5: falhas de processamento). */
public enum EventStatus {
    SUCCESS,
    FAILURE;

    /** Aceita "success"/"failure" em qualquer caixa; ausente = SUCCESS. Valor desconhecido = vazio. */
    public static Optional<EventStatus> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.of(SUCCESS);
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "success" -> Optional.of(SUCCESS);
            case "failure" -> Optional.of(FAILURE);
            default -> Optional.empty();
        };
    }
}
