package com.devguard.incident;

import com.devguard.incident.IncidentCorrelator.Attach;
import com.devguard.incident.IncidentCorrelator.Decision;
import com.devguard.incident.IncidentCorrelator.Ignore;
import com.devguard.incident.IncidentCorrelator.Open;
import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.integrity.run.DivergenceSync.Severity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Recebe um sinal e aplica a decisão do IncidentCorrelator no banco.
 *
 * Os limites são configuráveis (application.yaml), porque "quanto tempo
 * entre dois sinais ainda é o mesmo problema?" depende do negócio:
 *   devguard.incidents.correlation-window-minutes (padrão 60)
 *   devguard.incidents.min-severity-to-open        (padrão HIGH)
 */
@Service
public class IncidentCorrelationService {

    private static final Logger log = LoggerFactory.getLogger(IncidentCorrelationService.class);

    private final IncidentRepository repository;
    private final ApplicationEventPublisher events;
    private final Duration window;
    private final Severity minSeverityToOpen;

    public IncidentCorrelationService(IncidentRepository repository, ApplicationEventPublisher events,
                                      @Value("${devguard.incidents.correlation-window-minutes:60}") int windowMinutes,
                                      @Value("${devguard.incidents.min-severity-to-open:HIGH}") Severity minSeverityToOpen) {
        this.repository = repository;
        this.events = events;
        this.window = Duration.ofMinutes(windowMinutes);
        this.minSeverityToOpen = minSeverityToOpen;
    }

    /** O que aconteceu com o sinal. Útil para log e para os testes. */
    public sealed interface Outcome permits Opened, Attached, Ignored {
    }

    public record Opened(UUID incidentId, int number) implements Outcome {
    }

    public record Attached(UUID incidentId) implements Outcome {
    }

    public record Ignored(String reason) implements Outcome {
    }

    /**
     * REQUIRES_NEW, e não o padrão (REQUIRED). Quem chama é um listener
     * AFTER_COMMIT: a transação da origem já fez commit, mas continua
     * "pendurada" na thread até os callbacks terminarem. Com REQUIRED, este
     * método entraria NELA — e o que gravasse aqui nunca seria commitado
     * (o commit dela já passou). Armadilha documentada do Spring.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Outcome ingest(IncidentSignal signal) {
        repository.lockProject(signal.projectId());
        Decision decision = IncidentCorrelator.decide(repository.findActive(signal.projectId()), signal.severity(),
                Instant.now(), window, minSeverityToOpen);

        return switch (decision) {
            case Open open -> {
                int number = repository.nextNumber(signal.projectId());
                UUID incidentId = repository.insertIncident(signal, number);
                repository.insertSignal(incidentId, signal);
                repository.addEvent(incidentId, null, "OPENED", null, Status.OPEN, signal.title());
                log.info("Incidente INC-{} aberto no projeto {}: {}", number, signal.projectId(), signal.title());
                // Dentro da transação: o e-mail (AFTER_COMMIT) só sai se o incidente foi gravado.
                events.publishEvent(new IncidentOpened(incidentId, signal.organizationId(), signal.projectId(), number,
                        signal.title(), signal.severity(), signal.occurredAt()));
                yield new Opened(incidentId, number);
            }
            case Attach attach -> {
                if (repository.insertSignal(attach.incidentId(), signal)) {
                    repository.addEvent(attach.incidentId(), null, "SIGNAL_ATTACHED", null, null, signal.title());
                    if (attach.raiseSeverityTo() != null) {
                        repository.raiseSeverity(attach.incidentId(), attach.raiseSeverityTo());
                        repository.addEvent(attach.incidentId(), null, "SEVERITY_RAISED", null, null,
                                "Gravidade elevada para " + attach.raiseSeverityTo() + " por um sinal novo.");
                    }
                    if (attach.reopen()) {
                        repository.reopenFromMitigated(attach.incidentId());
                        repository.addEvent(attach.incidentId(), null, "STATUS_CHANGED", Status.MITIGATED,
                                Status.INVESTIGATING, "Novo sinal depois da mitigação: o problema voltou.");
                    }
                }
                yield new Attached(attach.incidentId());
            }
            case Ignore ignore -> new Ignored(ignore.reason());
        };
    }
}
