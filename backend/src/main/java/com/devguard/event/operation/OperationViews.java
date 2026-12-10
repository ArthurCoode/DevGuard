package com.devguard.event.operation;

import com.devguard.event.operation.TimelineBuilder.Timeline;
import com.devguard.event.sequence.SequenceEvaluator.Evaluation;

import java.time.Instant;
import java.util.UUID;

public final class OperationViews {

    private OperationViews() {
    }

    /** Vêm do job de sequências (até ~30 s defasados); nulos se a operação não segue nenhuma sequência. */
    public record OperationSummary(UUID id, String correlationId, String environment, String status,
                                   Instant firstEventAt, Instant lastEventAt, long durationMs,
                                   int eventCount, int failureCount, String lastEventName, String lastEventSource,
                                   UUID sequenceId, String sequenceName, String sequenceStatus, String missingStep) {
    }

    public record SequenceProgress(UUID sequenceId, String name, Evaluation evaluation) {
    }

    /** truncated: a operação tem mais eventos do que o limite exibido. */
    public record OperationDetail(UUID id, String correlationId, String environment, Timeline timeline,
                                  SequenceProgress sequence, boolean truncated) {
    }

    public record OperationFilter(String status, String sequenceStatus, String environment, String correlationId,
                                  Instant from, Instant to, String cursor, Integer limit) {
    }
}
