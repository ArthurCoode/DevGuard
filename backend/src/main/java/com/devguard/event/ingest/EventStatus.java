package com.devguard.event.ingest;

import java.util.Locale;
import java.util.Optional;

public enum EventStatus {
    SUCCESS,
    FAILURE;

    /** Valor desconhecido vira vazio (e o validador recusa). */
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
