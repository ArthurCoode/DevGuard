package com.devguard.incident;

import com.devguard.alert.AlertStateChanged;
import com.devguard.integrity.run.IntegrityRunFinished;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * AFTER_COMMIT: só correlaciona o que foi gravado. fallbackExecution: a execução de integridade que falha
 * publica fora de transação. Nunca deixa exceção escapar: a falha da correlação não pode parecer falha da origem.
 */
@Component
public class IncidentSignalListener {

    private static final Logger log = LoggerFactory.getLogger(IncidentSignalListener.class);

    private final IncidentCorrelationService correlation;

    public IncidentSignalListener(IncidentCorrelationService correlation) {
        this.correlation = correlation;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onAlert(AlertStateChanged event) {
        // Só a abertura é sinal: alerta resolvido não fecha incidente; quem encerra é uma pessoa.
        if (event.transition() == AlertStateChanged.Transition.OPENED) {
            ingest(IncidentSignal.from(event));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onIntegrityRun(IntegrityRunFinished event) {
        IncidentSignal signal = IncidentSignal.from(event);
        if (signal != null) {
            ingest(signal);
        }
    }

    private void ingest(IncidentSignal signal) {
        try {
            correlation.ingest(signal);
        } catch (RuntimeException e) {
            log.error("Falha ao correlacionar sinal {} do projeto {}", signal.kind(), signal.projectId(), e);
        }
    }
}
