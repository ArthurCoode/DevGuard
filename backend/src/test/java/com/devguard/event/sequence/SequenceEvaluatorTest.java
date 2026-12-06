package com.devguard.event.sequence;

import com.devguard.event.sequence.SequenceEvaluator.Evaluation;
import com.devguard.event.sequence.SequenceEvaluator.ExpectedStep;
import com.devguard.event.sequence.SequenceEvaluator.Status;
import com.devguard.event.sequence.SequenceEvaluator.StepState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sequência "Venda": pedido -> pagamento em 120 s -> nota fiscal em 300 s. */
class SequenceEvaluatorTest {

    private static final Instant T0 = Instant.parse("2026-12-06T13:00:00Z");

    private static final List<ExpectedStep> VENDA = List.of(
            new ExpectedStep(1, "order.created", 0),
            new ExpectedStep(2, "payment.approved", 120),
            new ExpectedStep(3, "erp.invoice.created", 300));

    private static Map<String, Instant> occurred(Object... nameAndSeconds) {
        Map<String, Instant> map = new HashMap<>();
        for (int i = 0; i < nameAndSeconds.length; i += 2) {
            map.put((String) nameAndSeconds[i], T0.plusSeconds((Integer) nameAndSeconds[i + 1]));
        }
        return map;
    }

    @Test
    void tudoNoPrazoEhCompleted() {
        Evaluation result = SequenceEvaluator.evaluate(VENDA,
                occurred("order.created", 0, "payment.approved", 30, "erp.invoice.created", 200), T0.plusSeconds(600));

        assertEquals(Status.COMPLETED, result.status());
        assertNull(result.missingStep());
        assertNull(result.nextDeadline());
        assertTrue(result.lateSteps().isEmpty());
    }

    @Test
    void faltandoEtapaDentroDoPrazoEhInProgressComProximoPrazo() {
        Evaluation result = SequenceEvaluator.evaluate(VENDA,
                occurred("order.created", 0), T0.plusSeconds(60));

        assertEquals(Status.IN_PROGRESS, result.status());
        assertEquals(T0.plusSeconds(120), result.nextDeadline()); // o prazo mais próximo: pagamento
        assertEquals(StepState.PENDING, result.steps().get(1).state());
    }

    /** "Evento ausente": o prazo venceu e a etapa não chegou. */
    @Test
    void prazoVencidoSemOEventoEhStalledEApontaAEtapa() {
        Evaluation result = SequenceEvaluator.evaluate(VENDA,
                occurred("order.created", 0, "payment.approved", 30), T0.plusSeconds(301));

        assertEquals(Status.STALLED, result.status());
        assertEquals("erp.invoice.created", result.missingStep());
        assertEquals(StepState.MISSING, result.steps().get(2).state());
    }

    @Test
    void apontaAPrimeiraEtapaAusenteNaOrdemDaSequencia() {
        Evaluation result = SequenceEvaluator.evaluate(VENDA,
                occurred("order.created", 0), T0.plusSeconds(1000));

        assertEquals("payment.approved", result.missingStep());
    }

    /** "Evento atrasado": chegou, mas depois do prazo. */
    @Test
    void etapaQueChegouDepoisDoPrazoEhCompletedLate() {
        Evaluation result = SequenceEvaluator.evaluate(VENDA,
                occurred("order.created", 0, "payment.approved", 200, "erp.invoice.created", 250), T0.plusSeconds(600));

        assertEquals(Status.COMPLETED_LATE, result.status());
        assertEquals(List.of("payment.approved"), result.lateSteps());
        assertEquals(StepState.DONE_LATE, result.steps().get(1).state());
    }

    /** Uma etapa ausente pesa mais que uma atrasada. */
    @Test
    void ausenteTemPrioridadeSobreAtrasado() {
        Evaluation result = SequenceEvaluator.evaluate(VENDA,
                occurred("order.created", 0, "payment.approved", 200), T0.plusSeconds(400));

        assertEquals(Status.STALLED, result.status());
        assertEquals(List.of("payment.approved"), result.lateSteps());
    }

    @Test
    void exatamenteNoPrazoAindaContaComoNoPrazo() {
        Evaluation chegou = SequenceEvaluator.evaluate(VENDA,
                occurred("order.created", 0, "payment.approved", 120, "erp.invoice.created", 300), T0.plusSeconds(600));
        Evaluation aindaNao = SequenceEvaluator.evaluate(VENDA,
                occurred("order.created", 0), T0.plusSeconds(120));

        assertEquals(Status.COMPLETED, chegou.status());
        assertEquals(Status.IN_PROGRESS, aindaNao.status());
    }

    /** Eventos fora de ordem: um evento que aconteceu "antes" do gatilho conta como feito. */
    @Test
    void etapaQueAconteceuAntesDoGatilhoContaComoFeita() {
        Evaluation result = SequenceEvaluator.evaluate(VENDA,
                occurred("payment.approved", -5, "order.created", 0, "erp.invoice.created", 10), T0.plusSeconds(20));

        assertEquals(Status.COMPLETED, result.status());
    }

    @Test
    void operacaoSemOGatilhoEhErroDeProgramacao() {
        try {
            SequenceEvaluator.evaluate(VENDA, occurred("payment.approved", 0), T0);
            throw new AssertionError("deveria ter lançado exceção");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("gatilho"));
        }
    }
}
