package com.devguard.event.operation;

import com.devguard.event.operation.TimelineBuilder.Timeline;

import java.time.Instant;
import java.util.UUID;

public final class OperationViews {

    private OperationViews() {
    }

    /** Item da listagem de operações (vem da tabela-resumo, sem tocar nos eventos). */
    public record OperationSummary(UUID id, String correlationId, String environment, String status,
                                   Instant firstEventAt, Instant lastEventAt, long durationMs,
                                   int eventCount, int failureCount, String lastEventName, String lastEventSource) {
    }

    /**
     * Detalhe: a timeline completa. truncated = true quando a operação tem mais
     * eventos do que o limite exibido (proteção contra operações gigantes).
     */
    public record OperationDetail(UUID id, String correlationId, String environment, Timeline timeline,
                                  boolean truncated) {
    }

    public record OperationFilter(String status, String environment, String correlationId,
                                  Instant from, Instant to, String cursor, Integer limit) {
    }
}
