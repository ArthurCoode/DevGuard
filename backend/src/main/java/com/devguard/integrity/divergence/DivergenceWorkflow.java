package com.devguard.integrity.divergence;

import com.devguard.integrity.run.DivergenceSync.Status;
import com.devguard.shared.web.ApiExceptions.BadRequestException;

import java.util.EnumSet;
import java.util.Set;

/**
 * Qualquer status pode ir para qualquer outro (fluxo rígido faz a equipe pular etapas).
 * Exige justificativa para fechar (RESOLVED ou IGNORED) e mudança de verdade (NEW -> NEW é engano).
 */
public final class DivergenceWorkflow {

    public static final Set<Status> OPEN = EnumSet.of(Status.NEW, Status.INVESTIGATING, Status.ACKNOWLEDGED);
    public static final Set<Status> CLOSED = EnumSet.of(Status.RESOLVED, Status.IGNORED);

    static final int MIN_JUSTIFICATION = 10;

    private DivergenceWorkflow() {
    }

    public static String validate(Status current, Status target, String note) {
        if (target == null) {
            throw new BadRequestException("Informe o novo status.");
        }
        if (current == target) {
            throw new BadRequestException("A divergência já está com o status " + target + ".");
        }
        String normalized = note == null || note.isBlank() ? null : note.strip();
        if (CLOSED.contains(target) && (normalized == null || normalized.length() < MIN_JUSTIFICATION)) {
            throw new BadRequestException("Para marcar como " + (target == Status.RESOLVED ? "resolvida" : "ignorada")
                    + ", escreva uma justificativa de pelo menos " + MIN_JUSTIFICATION + " caracteres "
                    + "(o que foi feito, ou por que não é um problema).");
        }
        return normalized;
    }

    public static boolean isClosed(Status status) {
        return CLOSED.contains(status);
    }
}
