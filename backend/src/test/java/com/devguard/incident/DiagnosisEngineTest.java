package com.devguard.incident;

import com.devguard.incident.DiagnosisEngine.Change;
import com.devguard.incident.DiagnosisEngine.Confidence;
import com.devguard.incident.DiagnosisEngine.Diagnosis;
import com.devguard.incident.DiagnosisEngine.Hypothesis;
import com.devguard.incident.DiagnosisEngine.Signal;
import com.devguard.incident.IncidentSignal.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosisEngineTest {

    private static final Instant T0 = Instant.parse("2026-12-07T14:00:00Z");
    private int minute;

    private Signal alert(String type) {
        return new Signal(UUID.randomUUID(), Kind.ALERT, type, Set.of(), "Alerta " + type, true,
                T0.plusSeconds(60L * minute++));
    }

    private Signal divergences(String... types) {
        return new Signal(UUID.randomUUID(), Kind.DIVERGENCES, null, Set.of(types), "Divergências " + String.join("+", types),
                true, T0.plusSeconds(60L * minute++));
    }

    private Signal runFailed() {
        return new Signal(UUID.randomUUID(), Kind.INTEGRITY_RUN_FAILED, null, Set.of(), "Verificação falhou", true,
                T0.plusSeconds(60L * minute++));
    }

    private static Hypothesis top(Diagnosis diagnosis) {
        return diagnosis.hypotheses().getFirst();
    }

    private static List<String> codes(Diagnosis diagnosis) {
        return diagnosis.hypotheses().stream().map(Hypothesis::code).toList();
    }

    @Test
    void semEventosMaisPedidosAusentesEIntegracaoForaDoAr() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(alert("NO_EVENTS"), divergences("MISSING_IN_RIGHT")));
        assertEquals("INTEGRATION_DOWN", top(d).code());
        assertEquals(Confidence.HIGH, top(d).confidence());
        assertEquals(2, top(d).evidence().size());
        assertFalse(top(d).checks().isEmpty());
    }

    @Test
    void falhasEmSerieMaisStatusDivergenteEFalhaNoDestino() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(alert("FAILURE_SPIKE"), divergences("STATUS_MISMATCH")));
        assertEquals("DOWNSTREAM_FAILURE", top(d).code());
        assertEquals(Confidence.HIGH, top(d).confidence());
    }

    @Test
    void operacoesParadasMaisStatusDivergenteEProcessamentoTravado() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(alert("OPERATIONS_STALLED"), divergences("STATUS_MISMATCH")));
        assertEquals("STUCK_PROCESSING", top(d).code());
        assertEquals(Confidence.HIGH, top(d).confidence());
    }

    @Test
    void eventosRejeitadosMaisValorDivergenteEMudancaDeContrato() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(alert("REJECTED_EVENTS"), divergences("VALUE_MISMATCH")));
        assertEquals("CONTRACT_CHANGE", top(d).code());
        assertEquals(Confidence.HIGH, top(d).confidence());
    }

    @Test
    void duplicadosComFalhasERetrySemIdempotencia() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(alert("FAILURE_SPIKE"), divergences("DUPLICATE")));
        assertTrue(codes(d).contains("DUPLICATE_PROCESSING"));
        Hypothesis duplicate = d.hypotheses().stream().filter(h -> h.code().equals("DUPLICATE_PROCESSING")).findFirst().orElseThrow();
        assertEquals(Confidence.HIGH, duplicate.confidence());
    }

    @Test
    void verificacaoFalhandoSemEventosEInfraestruturaForaDoAr() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(runFailed(), alert("NO_EVENTS")));
        assertTrue(codes(d).contains("BLIND_SPOT"));
        assertEquals(Confidence.HIGH, d.hypotheses().stream()
                .filter(h -> h.code().equals("BLIND_SPOT")).findFirst().orElseThrow().confidence());
    }

    @Test
    void sinalSozinhoDaConfiancaMedia() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(alert("FAILURE_SPIKE")));
        assertEquals("DOWNSTREAM_FAILURE", top(d).code());
        assertEquals(Confidence.MEDIUM, top(d).confidence());
    }

    @Test
    void ausentesSemAlertaEFalhaSilenciosa() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(divergences("MISSING_IN_RIGHT", "VALUE_MISMATCH")));
        assertEquals(List.of("SILENT_SYNC_FAILURE", "BUSINESS_RULE_MISMATCH"), codes(d));
    }

    @Test
    void comAlertaAsHipotesesSilenciosasSomem() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(alert("FAILURE_SPIKE"), divergences("MISSING_IN_RIGHT", "VALUE_MISMATCH")));
        assertFalse(codes(d).contains("SILENT_SYNC_FAILURE"));
        assertFalse(codes(d).contains("BUSINESS_RULE_MISMATCH"));
    }

    @Test
    void registroSoNoDestinoEHipoteseFraca() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(divergences("MISSING_IN_LEFT")));
        assertEquals("CREATED_OUTSIDE_FLOW", top(d).code());
        assertEquals(Confidence.LOW, top(d).confidence());
    }

    @Test
    void ordenaDaMaisProvavelParaAMenos() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of(
                divergences("MISSING_IN_LEFT"), alert("REJECTED_EVENTS"), alert("NO_EVENTS"), divergences("MISSING_IN_RIGHT")));
        List<Confidence> confidences = d.hypotheses().stream().map(Hypothesis::confidence).toList();
        for (int i = 1; i < confidences.size(); i++) {
            assertTrue(confidences.get(i - 1).compareTo(confidences.get(i)) >= 0, "fora de ordem: " + confidences);
        }
        assertEquals("INTEGRATION_DOWN", top(d).code());
    }

    @Test
    void observacoesTrazemPrimeiroSintomaESinaisParados() {
        Signal first = alert("NO_EVENTS");
        Signal later = new Signal(UUID.randomUUID(), Kind.DIVERGENCES, null, Set.of("MISSING_IN_RIGHT"), "Depois", false,
                T0.plusSeconds(3600));
        Diagnosis d = DiagnosisEngine.diagnose(List.of(later, first));
        assertEquals("Primeiro sintoma: Alerta NO_EVENTS.", d.observations().getFirst());
        assertTrue(d.observations().contains("1 de 2 sinais ainda ativos."));
    }

    @Test
    void semSinaisNaoHaHipotese() {
        Diagnosis d = DiagnosisEngine.diagnose(List.of());
        assertTrue(d.hypotheses().isEmpty());
        assertTrue(d.observations().isEmpty());
    }

    private static Change change(int number, String risk, long minutesBeforeT0) {
        return new Change(UUID.randomUUID(), number, "PR " + number, risk, T0.minusSeconds(60 * minutesBeforeT0));
    }

    @Test
    void prDeRiscoAltoPoucoAntesDoPrimeiroSinalViraHipoteseForte() {
        Signal spike = alert("FAILURE_SPIKE");
        Diagnosis d = DiagnosisEngine.diagnose(List.of(spike),
                List.of(change(41, "LOW", 30), change(42, "HIGH", 35)));
        Hypothesis h = d.hypotheses().stream().filter(x -> x.code().equals("RECENT_CHANGE")).findFirst().orElseThrow();
        assertEquals(Confidence.HIGH, h.confidence());
        assertTrue(h.explanation().contains("PR #42"), h.explanation());
        assertTrue(h.explanation().contains("35 min"), h.explanation());
        assertTrue(h.explanation().contains("Outras 1 mudança(s)"), h.explanation());
        assertEquals(spike.id(), h.evidence().getFirst().signalId());
    }

    @Test
    void mudancaForaDaJanelaOuDepoisDoSinalNaoEntra() {
        Signal spike = alert("FAILURE_SPIKE");
        Diagnosis d = DiagnosisEngine.diagnose(List.of(spike),
                List.of(change(1, "CRITICAL", 7 * 60), change(2, "CRITICAL", -10)));
        assertFalse(d.hypotheses().stream().anyMatch(x -> x.code().equals("RECENT_CHANGE")));
    }

    @Test
    void riscoBaixoDaConfiancaBaixaESemMudancasNadaMuda() {
        Signal spike = alert("FAILURE_SPIKE");
        Hypothesis h = DiagnosisEngine.diagnose(List.of(spike), List.of(change(7, "LOW", 5))).hypotheses().stream()
                .filter(x -> x.code().equals("RECENT_CHANGE")).findFirst().orElseThrow();
        assertEquals(Confidence.LOW, h.confidence());
        assertEquals(DiagnosisEngine.diagnose(List.of(spike)).hypotheses(),
                DiagnosisEngine.diagnose(List.of(spike), List.of()).hypotheses());
    }
}
