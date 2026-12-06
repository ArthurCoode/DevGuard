package com.devguard.integrity.divergence;

import com.devguard.integrity.rule.IntegrityComparator.FindingType;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.integrity.run.DivergenceSync.Status;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class DivergenceDtos {

    private DivergenceDtos() {
    }

    public record UserRef(UUID id, String name) {
    }

    /**
     * Item da lista (spec 7.7). leftValue/rightValue vêm null para VIEWER
     * (valuesHidden = true): os valores vêm do banco do cliente e podem ser
     * dado pessoal ou financeiro.
     */
    public record DivergenceView(UUID id, UUID ruleId, String ruleName, FindingType type, Severity severity,
                                 String recordKey, String field, String leftValue, String rightValue,
                                 boolean valuesHidden, String message, Status status, UserRef assignee,
                                 boolean stillPresent, Instant firstSeenAt, Instant lastSeenAt, Instant clearedAt,
                                 int occurrenceCount) {
    }

    /** Uma linha do histórico. actor null = a própria DevGuard (o motor de verificação). */
    public record EventView(UUID id, String action, UserRef actor, Status fromStatus, Status toStatus, String note,
                            Instant createdAt) {
    }

    /** Tela de detalhe: tudo da lista + resolução + histórico completo. */
    public record DivergenceDetail(DivergenceView divergence, String resolutionNote, UserRef resolvedBy,
                                   Instant resolvedAt, UUID lastRunId, List<EventView> events) {
    }

    /** nextCursor nulo = acabou. */
    public record Page<T>(List<T> items, String nextCursor) {
    }

    /**
     * Números para o topo da tela (e, no futuro, para alertas):
     * quantas abertas, por gravidade, e quantas sem ninguém cuidando.
     */
    public record Summary(Map<Status, Long> byStatus, long open, Map<Severity, Long> openBySeverity,
                          long openUnassigned, long openStillPresent) {
    }

    public record StatusRequest(@NotNull Status status, @Size(max = 2000) String note) {
    }

    /** userId null = tirar o responsável. */
    public record AssigneeRequest(UUID userId) {
    }

    public record SeverityRequest(@NotNull Severity severity) {
    }

    public record CommentRequest(@NotBlank @Size(max = 2000) String note) {
    }
}
