package com.devguard.event.operation;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/**
 * Monta a timeline de uma operação a partir dos seus eventos (spec 6.4).
 *
 * Classe PURA: recebe os eventos e o "agora" e devolve a timeline calculada.
 * Toda a lógica de "onde parou", "etapa mais lenta" e "primeira falha" mora
 * aqui e é testada sem banco — o serviço só busca os dados e chama build().
 */
public final class TimelineBuilder {

    private TimelineBuilder() {
    }

    /** Um evento como veio do banco. */
    public record RawEvent(UUID id, String eventId, String name, String source, String status,
                           String errorMessage, Instant occurredAt, Instant receivedAt, int duplicateCount) {
        boolean failed() {
            return "FAILURE".equals(status);
        }
    }

    /**
     * Uma etapa da timeline.
     *  - sinceStartMs:     tempo desde o primeiro evento da operação
     *  - sincePreviousMs:  tempo desde a etapa anterior (null na primeira) — a "duração entre etapas"
     *  - deliveryDelayMs:  quanto o evento demorou para CHEGAR (recebido - ocorrido).
     *                      Atraso alto aqui aponta para fila ou rede, não para o processamento.
     */
    public record Step(int index, UUID id, String eventId, String name, String source, String status,
                       String errorMessage, Instant occurredAt, Instant receivedAt, long sinceStartMs,
                       Long sincePreviousMs, long deliveryDelayMs, int duplicateCount) {
    }

    public record StepRef(String name, String source, Instant at, String errorMessage) {
    }

    public record SlowestStep(String from, String to, long durationMs) {
    }

    public record Summary(String status, int eventCount, int failureCount, Instant firstEventAt, Instant lastEventAt,
                          long durationMs, long silentForMs, List<String> sources, StepRef lastStep,
                          StepRef firstFailure, SlowestStep slowestStep) {
    }

    public record Timeline(Summary summary, List<Step> steps) {
    }

    public static Timeline build(List<RawEvent> events, Instant now) {
        if (events.isEmpty()) {
            throw new IllegalArgumentException("Uma operação tem pelo menos um evento.");
        }

        // Ordem pelo momento em que ACONTECEU (não em que chegou). Desempates
        // estáveis por recebimento e id, para a timeline nunca "pular" entre recargas.
        List<RawEvent> ordered = events.stream()
                .sorted(Comparator.comparing(RawEvent::occurredAt)
                        .thenComparing(RawEvent::receivedAt)
                        .thenComparing(RawEvent::id))
                .toList();

        Instant start = ordered.getFirst().occurredAt();
        List<Step> steps = new ArrayList<>();
        LinkedHashSet<String> sources = new LinkedHashSet<>(); // mantém a ordem de aparição
        RawEvent firstFailure = null;
        SlowestStep slowest = null;
        int failures = 0;

        for (int i = 0; i < ordered.size(); i++) {
            RawEvent current = ordered.get(i);
            RawEvent previous = i == 0 ? null : ordered.get(i - 1);
            Long sincePrevious = previous == null ? null : millis(previous.occurredAt(), current.occurredAt());

            steps.add(new Step(i + 1, current.id(), current.eventId(), current.name(), current.source(),
                    current.status(), current.errorMessage(), current.occurredAt(), current.receivedAt(),
                    millis(start, current.occurredAt()), sincePrevious,
                    millis(current.occurredAt(), current.receivedAt()), current.duplicateCount()));

            sources.add(current.source());
            if (current.failed()) {
                failures++;
                if (firstFailure == null) {
                    firstFailure = current;
                }
            }
            if (sincePrevious != null && (slowest == null || sincePrevious > slowest.durationMs())) {
                slowest = new SlowestStep(previous.name(), current.name(), sincePrevious);
            }
        }

        RawEvent last = ordered.getLast();
        Summary summary = new Summary(
                failures > 0 ? "FAILED" : "OK",
                ordered.size(),
                failures,
                start,
                last.occurredAt(),
                millis(start, last.occurredAt()),
                Math.max(0, millis(last.occurredAt(), now)),
                List.copyOf(sources),
                ref(last),
                firstFailure == null ? null : ref(firstFailure),
                slowest);

        return new Timeline(summary, List.copyOf(steps));
    }

    private static StepRef ref(RawEvent event) {
        return new StepRef(event.name(), event.source(), event.occurredAt(), event.errorMessage());
    }

    private static long millis(Instant from, Instant to) {
        return Duration.between(from, to).toMillis();
    }
}
