package com.devguard.event.sequence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Compara uma operação com a sequência esperada (spec 6.5).
 *
 * Classe PURA: recebe as etapas esperadas, QUANDO cada evento da operação
 * aconteceu pela primeira vez e o "agora". Não sabe nada de banco, de job ou
 * de HTTP — por isso a mesma regra é usada pelo job (para gravar o status)
 * e pela timeline (para desenhar o progresso), e é testada isoladamente.
 *
 * Os prazos contam a partir do evento GATILHO (1ª etapa). Contar do gatilho,
 * e não da etapa anterior, é o que o negócio costuma perguntar: "a nota
 * fiscal saiu em até 5 minutos depois do pedido?".
 */
public final class SequenceEvaluator {

    private SequenceEvaluator() {
    }

    public enum Status {
        /** Faltam etapas, mas nenhum prazo venceu ainda. */
        IN_PROGRESS,
        /** Todas as etapas chegaram no prazo. */
        COMPLETED,
        /** Todas chegaram, mas pelo menos uma depois do prazo ("evento atrasado"). */
        COMPLETED_LATE,
        /** Uma etapa não chegou e o prazo dela já venceu ("evento ausente"). */
        STALLED
    }

    public enum StepState { DONE, DONE_LATE, PENDING, MISSING }

    public record ExpectedStep(int position, String eventName, long maxDelaySeconds) {
    }

    public record StepProgress(int position, String eventName, StepState state, Instant deadline,
                               Instant occurredAt) {
    }

    public record Evaluation(Status status, List<StepProgress> steps, String missingStep,
                             Instant nextDeadline, List<String> lateSteps) {
    }

    /**
     * @param expected          etapas da sequência (a 1ª é o gatilho)
     * @param firstOccurrences  nome do evento -> quando ele aconteceu pela 1ª vez nesta operação
     * @param now               instante da avaliação
     */
    public static Evaluation evaluate(List<ExpectedStep> expected, Map<String, Instant> firstOccurrences,
                                      Instant now) {
        if (expected.isEmpty()) {
            throw new IllegalArgumentException("A sequência precisa de pelo menos uma etapa.");
        }
        List<ExpectedStep> ordered = expected.stream()
                .sorted(Comparator.comparingInt(ExpectedStep::position))
                .toList();

        Instant start = firstOccurrences.get(ordered.getFirst().eventName());
        if (start == null) {
            throw new IllegalArgumentException("A operação não contém o evento gatilho da sequência.");
        }

        List<StepProgress> steps = new ArrayList<>();
        for (ExpectedStep step : ordered) {
            Instant deadline = start.plusSeconds(step.maxDelaySeconds());
            Instant occurred = firstOccurrences.get(step.eventName());
            StepState state;
            if (occurred != null) {
                state = occurred.isAfter(deadline) ? StepState.DONE_LATE : StepState.DONE;
            } else {
                state = now.isAfter(deadline) ? StepState.MISSING : StepState.PENDING;
            }
            steps.add(new StepProgress(step.position(), step.eventName(), state, deadline, occurred));
        }

        String missing = steps.stream()
                .filter(s -> s.state() == StepState.MISSING)
                .map(StepProgress::eventName)
                .findFirst().orElse(null);
        Instant nextDeadline = steps.stream()
                .filter(s -> s.state() == StepState.PENDING)
                .map(StepProgress::deadline)
                .min(Comparator.naturalOrder()).orElse(null);
        List<String> late = steps.stream()
                .filter(s -> s.state() == StepState.DONE_LATE)
                .map(StepProgress::eventName)
                .toList();

        // Ordem de gravidade: faltou algo vencido > ainda falta algo > chegou tudo, com atraso > ok.
        Status status;
        if (missing != null) {
            status = Status.STALLED;
        } else if (nextDeadline != null) {
            status = Status.IN_PROGRESS;
        } else if (!late.isEmpty()) {
            status = Status.COMPLETED_LATE;
        } else {
            status = Status.COMPLETED;
        }

        return new Evaluation(status, List.copyOf(steps), missing, nextDeadline, late);
    }
}
