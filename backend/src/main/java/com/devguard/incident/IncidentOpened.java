package com.devguard.incident;

import com.devguard.integrity.run.DivergenceSync.Severity;

import java.time.Instant;
import java.util.UUID;

/** Evento interno: "um incidente foi aberto". Quem avisa (e-mail hoje) escuta; a correlação não sabe de e-mail. */
public record IncidentOpened(UUID incidentId, UUID organizationId, UUID projectId, int number, String title,
                             Severity severity, Instant at) {
}
