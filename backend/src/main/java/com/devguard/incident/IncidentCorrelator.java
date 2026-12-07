package com.devguard.incident;

import com.devguard.integrity.run.DivergenceSync.Severity;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Decide o destino de um SINAL novo (alerta aberto, divergências novas,
 * verificação que falhou). Classe PURA: recebe o incidente ativo do projeto
 * (se houver) e devolve uma decisão. Quem grava é o IncidentService.
 *
 * REGRAS (explícitas de propósito: a equipe precisa entender POR QUE dois
 * sinais caíram no mesmo incidente):
 *
 *   1. Existe incidente ATIVO (não resolvido) no projeto e o último sinal dele
 *      foi há no máximo {window}?  -> ANEXA a ele.
 *      Problemas reais vêm em "rajada": o ERP cai, em minutos chegam o alerta
 *      de falhas, o de operações paradas e as divergências.
 *   2. Senão, o sinal é grave o bastante (>= minSeverityToOpen)? -> ABRE um novo.
 *   3. Senão -> IGNORA (fica só na tela de origem: alertas ou divergências).
 *      Uma divergência de gravidade média sozinha não é um "incidente".
 *
 * Se o incidente estava MITIGADO e chegou sinal novo, ele VOLTA para
 * "em investigação": a mitigação não segurou.
 */
public final class IncidentCorrelator {

    public enum Status { OPEN, INVESTIGATING, MITIGATED, RESOLVED }

    /** O incidente ativo mais recente do projeto, como o correlator precisa vê-lo. */
    public record Active(UUID id, Status status, Severity severity, boolean severityLocked, Instant lastSignalAt) {
    }

    public sealed interface Decision permits Attach, Open, Ignore {
    }

    /**
     * @param raiseSeverityTo nova gravidade do incidente, se o sinal é mais grave (e ninguém travou a gravidade)
     * @param reopen          estava MITIGATED: volta para INVESTIGATING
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
