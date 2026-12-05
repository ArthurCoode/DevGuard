package com.devguard.event.ingest;

import java.time.Instant;
import java.util.Map;

/**
 * Corpo do POST /api/ingest/events (spec 6.2). Exemplo:
 *
 * {
 *   "eventId": "evt_7f3a9c",              <- id no sistema de origem (idempotência)
 *   "name": "payment.approved",
 *   "source": "payment-service",
 *   "environment": "production",          <- slug de um ambiente do projeto
 *   "correlationId": "order-48213",       <- agrupa os eventos de uma operação
 *   "occurredAt": "2026-12-05T13:02:26Z",
 *   "status": "success",                  <- opcional: "success" (padrão) ou "failure"
 *   "errorMessage": null,                 <- recomendado quando status = failure
 *   "payload": { ... },                   <- livre
 *   "metadata": { ... }                   <- livre
 * }
 *
 * Os campos são tipos "frouxos" (String, Map) de propósito: a validação é
 * feita pelo EventValidator, que acumula TODOS os erros numa só resposta, em
 * vez de parar no primeiro. Isso poupa idas e vindas de quem está integrando.
 */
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
