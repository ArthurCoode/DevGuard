package com.devguard.incident;

import com.devguard.incident.IncidentCorrelator.Active;
import com.devguard.incident.IncidentCorrelator.Attach;
import com.devguard.incident.IncidentCorrelator.Decision;
import com.devguard.incident.IncidentCorrelator.Ignore;
import com.devguard.incident.IncidentCorrelator.Open;
import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.integrity.run.DivergenceSync.Severity;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IncidentCorrelatorTest {

    private static final Instant NOW = Instant.parse("2026-12-07T18:00:00Z");
    private static final Duration WINDOW = Duration.ofMinutes(60);

    private static Optional<Active> active(Status status, Severity severity, boolean locked, int minutesAgo) {
        return Optional.of(new Active(UUID.randomUUID(), status, severity, locked, NOW.minusSeconds(minutesAgo * 60L)));
    }

    private static Decision decide(Optional<Active> active, Severity signal) {
        return IncidentCorrelator.decide(active, signal, NOW, WINDOW, Severity.HIGH);
    }

    @Test
    void semIncidenteAtivoSinalGraveAbre() {
        assertInstanceOf(Open.class, decide(Optional.empty(), Severity.HIGH));
        assertInstanceOf(Open.class, decide(Optional.empty(), Severity.CRITICAL));
    }

    /** Divergência média sozinha não é incidente: fica só na tela de divergências. */
    @Test
    void semIncidenteAtivoSinalLeveEIgnorado() {
        Ignore ignore = assertInstanceOf(Ignore.class, decide(Optional.empty(), Severity.MEDIUM));
        assertTrue(ignore.reason().contains("abaixo de HIGH"));
    }

    @Test
    void dentroDaJanelaAnexaAteSinalLeve() {
        Optional<Active> incident = active(Status.OPEN, Severity.HIGH, false, 59);
        Attach attach = assertInstanceOf(Attach.class, decide(incident, Severity.LOW));
        assertEquals(incident.get().id(), attach.incidentId());
        assertNull(attach.raiseSeverityTo());
    }

    @Test
    void limiteExatoDaJanelaAindaAnexa() {
        assertInstanceOf(Attach.class, decide(active(Status.OPEN, Severity.HIGH, false, 60), Severity.HIGH));
    }

    /** Passou da janela: é outro problema, mesmo com o incidente antigo ainda aberto. */
    @Test
    void foraDaJanelaAbreOutro() {
        assertInstanceOf(Open.class, decide(active(Status.INVESTIGATING, Severity.HIGH, false, 61), Severity.HIGH));
        assertInstanceOf(Ignore.class, decide(active(Status.INVESTIGATING, Severity.HIGH, false, 61), Severity.MEDIUM));
    }

    @Test
    void sinalMaisGraveElevaAGravidade() {
        Attach attach = assertInstanceOf(Attach.class, decide(active(Status.OPEN, Severity.HIGH, false, 5), Severity.CRITICAL));
        assertEquals(Severity.CRITICAL, attach.raiseSeverityTo());
    }

    /** Alguém ajustou a gravidade à mão: a decisão humana vale. */
    @Test
    void gravidadeTravadaNaoSobe() {
        Attach attach = assertInstanceOf(Attach.class, decide(active(Status.OPEN, Severity.MEDIUM, true, 5), Severity.CRITICAL));
        assertNull(attach.raiseSeverityTo());
    }

    @Test
    void mitigadoComSinalNovoReabre() {
        assertTrue(assertInstanceOf(Attach.class, decide(active(Status.MITIGATED, Severity.HIGH, false, 10), Severity.HIGH)).reopen());
        assertFalse(assertInstanceOf(Attach.class, decide(active(Status.INVESTIGATING, Severity.HIGH, false, 10), Severity.HIGH)).reopen());
    }
}
