package com.devguard.incident;

import com.devguard.integrity.run.DivergenceSync.Severity;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Regras: incidente ativo com último sinal dentro da janela -> anexa (problema real vem em rajada);
 * senão, sinal grave o bastante -> abre; senão -> ignora. MITIGATED que recebe sinal novo volta a INVESTIGATING.
 */
public final class IncidentCorrelator {

    public enum Status { OPEN, INVESTIGATING, MITIGATED, RESOLVED }

    public record Active(UUID id, Status status, Severity severity, boolean severityLocked, Instant lastSignalAt) {
    }

    public sealed interface Decision permits Attach, Open, Ignore {
    }

    /**
     * @param raiseSeverityTo nova gravidade, se o sinal é mais grave e ninguém travou a gravidade
     * @param reopen estava MITIGATED: volta para INVESTIGATING
     */
    public record Attach(UUID incidentId, Severity raiseSeverityTo, boolean reopen) implements Decision {
    }

    public record Open() implements Decision {
    }

    public record Ignore(String reason) implements Decision {
    }

    private IncidentCorrelator() {
    }

    public static Decision decide(Optional<Active> active, Severity signalSeverity, Instant now, Duration window,
                                  Severity minSeverityToOpen) {
        if (active.isPresent() && !active.get().lastSignalAt().isBefore(now.minus(window))) {
            Active incident = active.get();
            Severity raise = !incident.severityLocked() && signalSeverity.compareTo(incident.severity()) > 0
                    ? signalSeverity : null;
            return new Attach(incident.id(), raise, incident.status() == Status.MITIGATED);
        }
        if (signalSeverity.compareTo(minSeverityToOpen) >= 0) {
            return new Open();
        }
        return new Ignore("gravidade " + signalSeverity + " abaixo de " + minSeverityToOpen
                + " e nenhum incidente ativo nos últimos " + window.toMinutes() + " min");
    }
}
