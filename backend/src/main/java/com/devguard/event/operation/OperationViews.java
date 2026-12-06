package com.devguard.event.operation;

import com.devguard.event.operation.TimelineBuilder.Timeline;
import com.devguard.event.sequence.SequenceEvaluator.Evaluation;

import java.time.Instant;
import java.util.UUID;

public final class OperationViews {

    private OperationViews() {
    }

    /** Item da listagem de operações (vem da tabela-resumo, sem tocar nos eventos). */
    /**
     * sequenceStatus/missingStep vêm do job de sequências (podem estar até
     * ~30 s defasados). Ficam nulos se a operação não segue nenhuma sequência.
     */
    public record OperationSummary(UUID id, String correlationId, String environment, String status,
                                   Instant firstEventAt, Instant lastEventAt, long durationMs,
                                   int eventCount, int failureCount, String lastEventName, String lastEventSource,
                                   UUID sequenceId, String sequenceName, String sequenceStatus, String missingStep) {
    }

    /** Progresso da operação na sequência, calculado NA HORA (sem esperar o job). */
    public record SequenceProgress(UUID sequenceId, String name, Evaluation evaluation) {
    }

    /**
     * Detalhe: a timeline completa. truncated = true quando a operação tem mais
     * eventos do que o limite exibido (proteção contra operações gigantes).
     */
    public record OperationDetail(UUID id, String correlationId, String environment, Timeline timeline,
                                  SequenceProgress sequence, boolean truncated) {
    }

    public record OperationFilter(String status, String sequenceStatus, String environment, String correlationId,
                                  Instant from, Instant to, String cursor, Integer limit) {
    }
}
