package com.devguard.incident;

import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.shared.web.ApiExceptions.BadRequestException;

/**
 * MITIGADO (o cliente parou de ser afetado) x RESOLVIDO (causa entendida e corrigida): para resolver,
 * a DevGuard exige causa raiz e resumo. Qualquer status pode ir para qualquer outro: fluxo rígido faz pular etapas.
 */
public final class IncidentWorkflow {

    static final int MIN_TEXT = 10;

    public record Validated(String note, String rootCause, String resolutionSummary) {
    }

    private IncidentWorkflow() {
    }

    public static Validated validate(Status current, Status target, String note, String rootCause,
                                     String resolutionSummary) {
        if (target == null) {
            throw new BadRequestException("Informe o novo status.");
        }
        if (current == target) {
            throw new BadRequestException("O incidente já está com o status " + target + ".");
        }
        String cleanRootCause = clean(rootCause);
        String cleanSummary = clean(resolutionSummary);
        if (target == Status.RESOLVED) {
            if (cleanRootCause == null || cleanRootCause.length() < MIN_TEXT) {
                throw new BadRequestException("Para resolver, descreva a causa raiz (pelo menos " + MIN_TEXT
                        + " caracteres): o que realmente provocou o problema.");
            }
            if (cleanSummary == null || cleanSummary.length() < MIN_TEXT) {
                throw new BadRequestException("Para resolver, descreva o que foi feito (pelo menos " + MIN_TEXT
                        + " caracteres).");
            }
        }
        return new Validated(clean(note), cleanRootCause, cleanSummary);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
