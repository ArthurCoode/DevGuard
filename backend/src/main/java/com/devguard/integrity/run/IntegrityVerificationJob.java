package com.devguard.integrity.run;

import com.devguard.integrity.rule.IntegrityRuleRepository;
import com.devguard.integrity.rule.IntegrityRuleRepository.RuleRow;
import com.devguard.integrity.run.IntegrityRunRepository.Trigger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reivindica, depois trabalha: numa transação curta trava as regras vencidas (SKIP LOCKED), agenda a próxima
 * e cria a execução RUNNING; fora dela, roda cada regra. A execução RUNNING + o índice "uma por regra"
 * impedem dois servidores de rodar a mesma regra.
 */
@Component
public class IntegrityVerificationJob {

    private static final Logger log = LoggerFactory.getLogger(IntegrityVerificationJob.class);

    static final int BATCH_SIZE = 10;
    static final int STALE_AFTER_MINUTES = 30;

    private final IntegrityRunRepository runRepository;
    private final IntegrityRuleRepository ruleRepository;
    private final IntegrityRunner runner;
    private final TransactionTemplate transaction;

    public IntegrityVerificationJob(IntegrityRunRepository runRepository, IntegrityRuleRepository ruleRepository,
                                    IntegrityRunner runner, TransactionTemplate transaction) {
        this.runRepository = runRepository;
        this.ruleRepository = ruleRepository;
        this.runner = runner;
        this.transaction = transaction;
    }

    record Claimed(UUID runId, RuleRow rule) {
    }

    @Scheduled(initialDelayString = "${devguard.integrity.initial-delay-ms:20000}",
            fixedDelayString = "${devguard.integrity.interval-ms:60000}")
    public void scheduledRun() {
        try {
            int stale = runRepository.failStale(STALE_AFTER_MINUTES);
            if (stale > 0) {
                log.warn("Integridade: {} execução(ões) interrompida(s) marcada(s) como FAILED", stale);
            }
            int total = 0;
            int processed;
            do {
                processed = runOnce();
                total += processed;
            } while (processed == BATCH_SIZE);
            if (total > 0) {
                log.info("Integridade: {} regra(s) executada(s)", total);
            }
        } catch (RuntimeException e) {
            // O @Scheduled tenta de novo no próximo intervalo.
            log.error("Integridade: falha no job de verificação", e);
        }
    }

    /** Público para os testes. */
    public int runOnce() {
        List<Claimed> claimed = transaction.execute(tx -> {
            List<Claimed> batch = new ArrayList<>();
            for (UUID ruleId : runRepository.lockDueRules(BATCH_SIZE)) {
                runRepository.scheduleNext(ruleId);
                Optional<RuleRow> rule = ruleRepository.findById(ruleId);
                // Vazio = alguém clicou "executar agora" e ela já está rodando.
                rule.flatMap(r -> runRepository.start(r, Trigger.SCHEDULED, null))
                        .ifPresent(runId -> batch.add(new Claimed(runId, rule.get())));
            }
            return batch;
        });
        if (claimed == null) {
            return 0;
        }
        for (Claimed item : claimed) {
            runner.execute(item.runId(), item.rule());
        }
        return claimed.size();
    }
}
