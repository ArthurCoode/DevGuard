package com.devguard.alert;

import java.time.Instant;
import java.util.UUID;

/** Evento interno: o job só publica o fato; cada canal de aviso é um listener separado. */
public record AlertStateChanged(
        Transition transition,
        UUID alertId,
        UUID organizationId,
        UUID projectId,
        String projectName,
        String ruleName,
        AlertPolicy.Type type,
        String title,
        Instant at
) {
    public enum Transition { OPENED, RESOLVED }
}
