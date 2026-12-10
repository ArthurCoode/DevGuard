package com.devguard.event.query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class EventViews {

    private EventViews() {
    }

    /** Sem payload: pode ser grande e conter dados sensíveis. */
    public record EventSummary(UUID id, String eventId, String name, String source, String environment,
                               String correlationId, String status, Instant occurredAt, Instant receivedAt,
                               int duplicateCount) {
    }

    public record EventDetail(EventSummary event, String errorMessage, Object payload, Object metadata,
                              Instant lastDuplicateAt) {
    }

    public record RejectedEventView(UUID id, Instant receivedAt, String reason, List<String> errors,
                                    String rawBody) {
    }

    public record Page<T>(List<T> items, String nextCursor) {
    }

    public record EventFilter(String environment, String name, String source, String status,
                              String correlationId, Instant from, Instant to, String cursor, Integer limit) {
    }
}
