package com.devguard.incident;

import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.shared.web.ApiExceptions.BadRequestException;

/**
 * Regras do ciclo de vida de um incidente:
 *
 *   OPEN ──► INVESTIGATING ──► MITIGATED ──► RESOLVED
 *     (alguém assumiu)   (sangramento parou)  (causa entendida e corrigida)
 *
 * MITIGADO x RESOLVIDO é a distinção mais importante: "reiniciei o servidor
 * e voltou" é MITIGAR (o cliente parou de ser afetado). RESOLVER é saber POR
 * QUE caiu e corrigir a causa — senão o mesmo incidente volta semana que vem.
 *
 * Por isso, para RESOLVER, a DevGuard exige por escrito:
 *   - causa raiz (o que realmente provocou o problema);
 *   - resumo da resolução (o que foi feito).
 * É o embrião de um "postmortem": o registro que evita repetir o erro.
 *
 * Qualquer status pode ir para qualquer outro (inclusive reabrir), pelo mesmo
 * motivo das divergências: fluxo rígido faz a equipe pular etapas à toa.
 */
public final class IncidentWorkflow {

    static final int MIN_TEXT = 10;

    /** Textos validados e normalizados (sem espaços nas pontas; null se vazios). */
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
