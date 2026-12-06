package com.devguard.integrity.divergence;

import com.devguard.integrity.run.DivergenceSync.Status;
import com.devguard.shared.web.ApiExceptions.BadRequestException;

import java.util.EnumSet;
import java.util.Set;

/**
 * Regras do fluxo de status de uma divergência (spec 7.7 e 7.8):
 *
 *   NEW ──► INVESTIGATING ──► ACKNOWLEDGED ──► RESOLVED
 *    │            │                 │
 *    └────────────┴─────────────────┴──────► IGNORED
 *
 * Qualquer status pode ir para qualquer outro (inclusive reabrir uma
 * resolvida): fluxo rígido demais faz a equipe "pular etapas" só para
 * chegar onde quer, e o histórico perde valor. O que a DevGuard EXIGE é:
 *
 *  1. JUSTIFICATIVA para fechar (RESOLVED ou IGNORED). Daqui a seis meses,
 *     "por que ignoramos isso?" precisa de resposta escrita, não de memória.
 *  2. Mudança de verdade: NEW -> NEW é um engano, não um evento.
 *
 * Classe pura (sem banco, sem Spring): as regras ficam fáceis de ler e de testar.
 */
public final class DivergenceWorkflow {

    /** Abertas = ainda pedem atenção de alguém. */
    public static final Set<Status> OPEN = EnumSet.of(Status.NEW, Status.INVESTIGATING, Status.ACKNOWLEDGED);
    public static final Set<Status> CLOSED = EnumSet.of(Status.RESOLVED, Status.IGNORED);

    static final int MIN_JUSTIFICATION = 10;

    private DivergenceWorkflow() {
    }

    /** Valida a transição e devolve a nota normalizada (sem espaços nas pontas, null se vazia). */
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
