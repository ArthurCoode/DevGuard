package com.devguard.incident;

import com.devguard.incident.DiagnosisEngine.Diagnosis;
import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.integrity.run.DivergenceSync.Severity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class IncidentDtos {

    private IncidentDtos() {
    }

    public record UserRef(UUID id, String name) {
    }

    /**
     * Item da lista. key = "INC-7": o número humano, para falar numa call.
     * activeSignals = quantos sinais AINDA estão acontecendo; 0 com o
     * incidente aberto quer dizer "os sintomas pararam, falta alguém encerrar".
     */
    public record IncidentView(UUID id, int number, String key, String title, Status status, Severity severity,
                               UserRef assignee, Instant openedAt, Instant lastSignalAt, int signalCount,
                               int activeSignals, Instant resolvedAt) {
    }

    public record SignalView(UUID id, IncidentSignal.Kind kind, Severity severity, String title, Instant occurredAt,
                             boolean active, UUID alertId, String alertType, UUID integrityRuleId,
                             String integrityRuleName, Integer divergenceCount, List<String> divergenceTypes) {
    }

    /** actor null = a própria DevGuard. */
    public record EventView(UUID id, String action, UserRef actor, Status fromStatus, Status toStatus, String note,
                            Instant createdAt) {
    }

    /** diagnosis: hipóteses de causa calculadas a partir dos sinais (DiagnosisEngine). */
    public record IncidentDetail(IncidentView incident, boolean severityLocked, Instant acknowledgedAt,
                                 Instant mitigatedAt, UserRef resolvedBy, String rootCause, String resolutionSummary,
                                 Diagnosis diagnosis, List<SignalView> signals, List<EventView> events) {
    }

    public record Page<T>(List<T> items, String nextCursor) {
    }
}
