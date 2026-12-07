package com.devguard.incident;

import com.devguard.alert.AlertStateChanged;
import com.devguard.integrity.run.IntegrityRunFinished;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Escuta os eventos internos de alertas e de integridade e os transforma em
 * sinais de incidente.
 *
 * TRÊS DETALHES IMPORTANTES:
 *
 * 1. AFTER_COMMIT: só correlaciona depois que a origem foi gravada de verdade.
 *    Se a transação do alerta desse rollback, não pode existir incidente
 *    apontando para um alerta que não existe.
 *
 * 2. fallbackExecution = true: a execução de integridade que FALHA publica o
 *    evento fora de qualquer transação. Sem essa opção, o Spring simplesmente
 *    ignoraria o evento (não há commit para esperar).
 *
 * 3. Nunca deixa exceção escapar. Depois do commit, o alerta já existe; se a
 *    correlação falhar, o certo é registrar no log — e não fazer a origem
 *    (o job de alertas, o motor de integridade) achar que ELA falhou.
 *
 * A transação própria fica no IncidentCorrelationService.ingest, com
 * REQUIRES_NEW (lá está o porquê).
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
        // Só ABERTURA é sinal. Alerta resolvido não fecha incidente: o sinal só
        // fica inativo (calculado na leitura), e quem encerra é uma pessoa.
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
