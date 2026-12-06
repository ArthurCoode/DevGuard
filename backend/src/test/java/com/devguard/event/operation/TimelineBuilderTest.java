package com.devguard.event.operation;

import com.devguard.event.operation.TimelineBuilder.RawEvent;
import com.devguard.event.operation.TimelineBuilder.Timeline;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimelineBuilderTest {

    private static final Instant T0 = Instant.parse("2026-12-05T13:00:00Z");

    private static RawEvent event(String name, String source, long occurredOffsetMs, long deliveryMs, String status) {
        Instant occurred = T0.plusMillis(occurredOffsetMs);
        return new RawEvent(UUID.randomUUID(), name, name, source, status, status.equals("FAILURE") ? "erro em " + name : null,
                occurred, occurred.plusMillis(deliveryMs), 0);
    }

    @Test
    void ordenaPeloMomentoEmQueAconteceuMesmoChegandoForaDeOrdem() {
        // Lista na ordem de CHEGADA: o segundo evento chegou por último.
        List<RawEvent> events = List.of(
                event("order.created", "shop", 0, 10, "SUCCESS"),
                event("inventory.reserved", "stock", 9_000, 10, "SUCCESS"),
                event("payment.approved", "gateway", 2_000, 30_000, "SUCCESS"));

        Timeline timeline = TimelineBuilder.build(events, T0.plusSeconds(60));

        assertEquals(List.of("order.created", "payment.approved", "inventory.reserved"),
                timeline.steps().stream().map(TimelineBuilder.Step::name).toList());
        assertEquals("inventory.reserved", timeline.summary().lastStep().name());
    }

    @Test
    void calculaIntervalosEEtapaMaisLenta() {
        Timeline timeline = TimelineBuilder.build(List.of(
                event("order.created", "shop", 0, 0, "SUCCESS"),
                event("payment.requested", "shop", 2_000, 0, "SUCCESS"),
                event("payment.approved", "gateway", 10_000, 0, "SUCCESS")), T0.plusSeconds(10));

        assertNull(timeline.steps().get(0).sincePreviousMs());
        assertEquals(2_000L, timeline.steps().get(1).sincePreviousMs());
        assertEquals(8_000L, timeline.steps().get(2).sincePreviousMs());
        assertEquals(10_000L, timeline.steps().get(2).sinceStartMs());
        assertEquals(10_000L, timeline.summary().durationMs());

        assertEquals("payment.requested", timeline.summary().slowestStep().from());
        assertEquals("payment.approved", timeline.summary().slowestStep().to());
        assertEquals(8_000L, timeline.summary().slowestStep().durationMs());
    }

    @Test
    void atrasoDeEntregaSeparaFilaLentaDeProcessamentoLento() {
        Timeline timeline = TimelineBuilder.build(List.of(
                event("a.b", "s", 0, 45_000, "SUCCESS")), T0.plusSeconds(60));

        assertEquals(45_000L, timeline.steps().getFirst().deliveryDelayMs());
    }

    @Test
    void falhaMarcaAOperacaoEApontaAPrimeiraFalha() {
        Timeline timeline = TimelineBuilder.build(List.of(
                event("order.created", "shop", 0, 0, "SUCCESS"),
                event("payment.approved", "gateway", 1_000, 0, "FAILURE"),
                event("payment.retry", "gateway", 5_000, 0, "FAILURE")), T0.plusSeconds(5));

        assertEquals("FAILED", timeline.summary().status());
        assertEquals(2, timeline.summary().failureCount());
        assertEquals("payment.approved", timeline.summary().firstFailure().name());
        assertEquals("erro em payment.approved", timeline.summary().firstFailure().errorMessage());
    }

    @Test
    void operacaoSaudavelNaoTemFalha() {
        Timeline timeline = TimelineBuilder.build(List.of(event("a.b", "s", 0, 0, "SUCCESS")), T0);

        assertEquals("OK", timeline.summary().status());
        assertNull(timeline.summary().firstFailure());
        assertNull(timeline.summary().slowestStep()); // um evento só: não há intervalo
    }

    @Test
    void sistemasEnvolvidosSemRepeticaoNaOrdemDeAparicao() {
        Timeline timeline = TimelineBuilder.build(List.of(
                event("a", "shop", 0, 0, "SUCCESS"),
                event("b", "gateway", 1, 0, "SUCCESS"),
                event("c", "shop", 2, 0, "SUCCESS"),
                event("d", "erp", 3, 0, "SUCCESS")), T0);

        assertEquals(List.of("shop", "gateway", "erp"), timeline.summary().sources());
    }

    /** "Onde a operação deixou de avançar": há quanto tempo não chega nada. */
    @Test
    void informaHaQuantoTempoAOperacaoEstaParada() {
        Timeline timeline = TimelineBuilder.build(List.of(
                event("payment.requested", "shop", 0, 0, "SUCCESS")), T0.plusSeconds(300));

        assertEquals(300_000L, timeline.summary().silentForMs());
        assertEquals("payment.requested", timeline.summary().lastStep().name());
    }

    @Test
    void listaVaziaEhErroDeProgramacao() {
        try {
            TimelineBuilder.build(List.of(), T0);
            throw new AssertionError("deveria ter lançado exceção");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("pelo menos um evento"));
        }
    }
}
