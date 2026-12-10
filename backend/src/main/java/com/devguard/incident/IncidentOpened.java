package com.devguard.incident;

import com.devguard.integrity.run.DivergenceSync.Severity;

import java.time.Instant;
import java.util.UUID;

public record IncidentOpened(UUID incidentId, UUID organizationId, UUID projectId, int number, String title,
                             Severity severity, Instant at) {
}
