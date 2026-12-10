package com.devguard.event.sequence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Classe pura, usada pelo job (para gravar) e pela timeline (para desenhar).
 * Prazos contam do gatilho: "a nota saiu em até 5 minutos depois do pedido?".
 */
public final class SequenceEvaluator {

    private SequenceEvaluator() {
    }

    public enum Status {
        IN_PROGRESS,
        COMPLETED,
        COMPLETED_LATE,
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

        // Ordem de gravidade: faltou algo vencido > ainda falta algo > chegou tudo com atraso > ok.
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
