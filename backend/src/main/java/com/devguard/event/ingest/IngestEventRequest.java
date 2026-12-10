package com.devguard.event.ingest;

import java.time.Instant;
import java.util.Map;

/** Campos "frouxos" (String, Map) de propósito: o EventValidator devolve TODOS os erros de uma vez. */
public record IngestEventRequest(
        String eventId,
        String name,
        String source,
        String environment,
        String correlationId,
        Instant occurredAt,
        String status,
        String errorMessage,
        Map<String, Object> payload,
        Map<String, Object> metadata
) {
}
