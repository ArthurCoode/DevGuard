package com.devguard.incident;

import com.devguard.alert.AlertPolicy;
import com.devguard.alert.AlertStateChanged;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.integrity.run.IntegrityRunFinished;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Adaptador: alertas e integridade viram um tipo só de sinal; o resto do módulo não sabe a origem. */
public record IncidentSignal(
        Kind kind,
        UUID organizationId,
        UUID projectId,
        Severity severity,
        String title,
        UUID alertId,
        String alertType,
        UUID integrityRunId,
        UUID integrityRuleId,
        Integer divergenceCount,
        List<String> divergenceTypes,
        Instant occurredAt
) {

    public enum Kind { ALERT, DIVERGENCES, INTEGRITY_RUN_FAILED }

    /**
     * NO_EVENTS: integração inteira fora do ar -> CRITICAL; falhas e operações paradas afetam clientes agora -> HIGH;
     * eventos rejeitados: sério, mas localizado -> MEDIUM.
     */
    static Severity severityOf(AlertPolicy.Type type) {
        return switch (type) {
            case NO_EVENTS -> Severity.CRITICAL;
            case FAILURE_SPIKE, OPERATIONS_STALLED -> Severity.HIGH;
            case REJECTED_EVENTS -> Severity.MEDIUM;
        };
    }

    static IncidentSignal from(AlertStateChanged event) {
        return new IncidentSignal(Kind.ALERT, event.organizationId(), event.projectId(), severityOf(event.type()),
                event.title(), event.alertId(), event.type().name(), null, null, null, List.of(), event.at());
    }

    /** null quando a execução não trouxe nada de novo (não é sinal). */
    static IncidentSignal from(IntegrityRunFinished event) {
        if (!event.succeeded()) {
            // Não conseguir verificar é um problema por si só. MEDIUM: não abre incidente sozinho.
            return new IncidentSignal(Kind.INTEGRITY_RUN_FAILED, event.organizationId(), event.projectId(),
                    Severity.MEDIUM, "Conferência \"" + event.ruleName() + "\" falhou: " + event.error(), null, null,
                    event.runId(), event.ruleId(), null, List.of(), event.at());
        }
        if (event.newFindings() == 0) {
            return null;
        }
        String title = event.newFindings() + (event.newFindings() == 1 ? " registro novo que não bate" : " registros novos que não batem")
                + " em \"" + event.ruleName() + "\"";
        return new IncidentSignal(Kind.DIVERGENCES, event.organizationId(), event.projectId(), event.maxSeverity(),
                title, null, null, event.runId(), event.ruleId(), event.newFindings(),
                List.copyOf(event.findingTypes()), event.at());
    }
}
