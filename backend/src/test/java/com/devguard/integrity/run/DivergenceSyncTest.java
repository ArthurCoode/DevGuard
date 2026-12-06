package com.devguard.integrity.run;

import com.devguard.integrity.rule.IntegrityComparator.Finding;
import com.devguard.integrity.rule.IntegrityComparator.FindingType;
import com.devguard.integrity.run.DivergenceSync.Existing;
import com.devguard.integrity.run.DivergenceSync.Plan;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.integrity.run.DivergenceSync.Status;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DivergenceSyncTest {

    private static Finding valor(String key, String a, String b) {
        return new Finding(FindingType.VALUE_MISMATCH, key, "total ↔ valor", a, b, "diferente");
    }

    private static Map<String, Existing> existing(Finding finding, Status status, boolean present, UUID id) {
        return Map.of(DivergenceSync.fingerprint(finding), new Existing(id, status, present));
    }

    @Test
    void achadoNovoViraInsercaoComGravidade() {
        Plan plan = DivergenceSync.plan(Map.of(), List.of(valor("1", "10", "9")), false);
        assertEquals(1, plan.inserts().size());
        assertEquals(Severity.HIGH, plan.inserts().getFirst().severity());
    }

    /** O valor mudou (9 -> 8), mas é o MESMO problema: atualiza, não duplica. */
    @Test
    void mesmoProblemaComValorDiferenteAtualiza() {
        UUID id = UUID.randomUUID();
        Plan plan = DivergenceSync.plan(existing(valor("1", "10", "9"), Status.INVESTIGATING, true, id),
                List.of(valor("1", "10", "8")), false);
        assertEquals(0, plan.inserts().size());
        assertEquals(id, plan.refreshes().getFirst().id());
        assertEquals("8", plan.refreshes().getFirst().finding().rightValue());
    }

    @Test
    void resolvidaQueVoltaReabre() {
        UUID id = UUID.randomUUID();
        Plan plan = DivergenceSync.plan(existing(valor("1", "10", "9"), Status.RESOLVED, false, id),
                List.of(valor("1", "10", "9")), false);
        assertTrue(plan.reappeared().getFirst().reopen());
        assertEquals(Status.RESOLVED, plan.reappeared().getFirst().previousStatus());
    }

    @Test
    void sumidaQueVoltaSemReabrirStatus() {
        UUID id = UUID.randomUUID();
        Plan plan = DivergenceSync.plan(existing(valor("1", "10", "9"), Status.ACKNOWLEDGED, false, id),
                List.of(valor("1", "10", "9")), false);
        assertFalse(plan.reappeared().getFirst().reopen());
    }

    /** Ignorada de propósito: não faz barulho quando aparece de novo. */
    @Test
    void ignoradaSoAtualiza() {
        UUID id = UUID.randomUUID();
        Plan plan = DivergenceSync.plan(existing(valor("1", "10", "9"), Status.IGNORED, false, id),
                List.of(valor("1", "10", "9")), false);
        assertEquals(0, plan.reappeared().size());
        assertEquals(1, plan.refreshes().size());
    }

    @Test
    void naoEncontradaMaisVaiParaCleared() {
        UUID id = UUID.randomUUID();
        Plan plan = DivergenceSync.plan(existing(valor("1", "10", "9"), Status.NEW, true, id), List.of(), false);
        assertEquals(List.of(id), plan.cleared());
    }

    /** Lista truncada: "não apareceu" pode ser "não coube". Não marcamos nada como sumido. */
    @Test
    void execucaoTruncadaNaoMarcaNadaComoSumido() {
        Plan plan = DivergenceSync.plan(existing(valor("1", "10", "9"), Status.NEW, true, UUID.randomUUID()),
                List.of(), true);
        assertEquals(List.of(), plan.cleared());
    }

    @Test
    void jaSumidaNaoSomeDeNovo() {
        Plan plan = DivergenceSync.plan(existing(valor("1", "10", "9"), Status.NEW, false, UUID.randomUUID()),
                List.of(), false);
        assertEquals(List.of(), plan.cleared());
    }

    @Test
    void fingerprintIgnoraValoresMasSeparaTipoChaveECampo() {
        assertEquals(DivergenceSync.fingerprint(valor("1", "10", "9")), DivergenceSync.fingerprint(valor("1", "99", "0")));
        assertNotEquals(DivergenceSync.fingerprint(valor("1", "10", "9")), DivergenceSync.fingerprint(valor("2", "10", "9")));
        Finding dupA = new Finding(FindingType.DUPLICATE, "1", "fonte A", "2", null, "x");
        Finding dupB = new Finding(FindingType.DUPLICATE, "1", "fonte B", "2", null, "x");
        assertNotEquals(DivergenceSync.fingerprint(dupA), DivergenceSync.fingerprint(dupB));
        // Separador: ("ab","c") e ("a","bc") não podem colidir.
        Finding ab = new Finding(FindingType.VALUE_MISMATCH, "ab", "c", null, null, "x");
        Finding a = new Finding(FindingType.VALUE_MISMATCH, "a", "bc", null, null, "x");
        assertNotEquals(DivergenceSync.fingerprint(ab), DivergenceSync.fingerprint(a));
        assertEquals(64, DivergenceSync.fingerprint(ab).length());
    }

    @Test
    void achadoRepetidoNaMesmaExecucaoContaUmaVez() {
        Plan plan = DivergenceSync.plan(Map.of(), List.of(valor("1", "10", "9"), valor("1", "10", "9")), false);
        assertEquals(1, plan.inserts().size());
    }
}
