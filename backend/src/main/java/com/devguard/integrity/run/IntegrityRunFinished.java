package com.devguard.integrity.run;

import com.devguard.integrity.run.DivergenceSync.Severity;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Só conta a novidade (divergências novas ou que reapareceram): senão cada execução de hora em hora
 * reacenderia o mesmo incidente.
 */
public record IntegrityRunFinished(
        UUID runId,
        UUID organizationId,
        UUID projectId,
        UUID ruleId,
        String ruleName,
        boolean succeeded,
        int newFindings,
        Severity maxSeverity,
        Set<String> findingTypes,
        String error,
        Instant at
) {
}
