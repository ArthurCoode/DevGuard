package com.devguard.retention;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Apaga o que passou do prazo, uma vez por dia. Guardar tudo para sempre custa disco, deixa as consultas
 * mais lentas e mantém dado pessoal (IP, payload) além do necessário, o que a LGPD pede para evitar.
 *
 * Em lotes, cada um na própria transação: apagar milhões de linhas de uma vez travaria a tabela e encheria o WAL.
 * Uma operação sai inteira (resumo + eventos): apagar só os eventos velhos deixaria a linha do tempo com buracos.
 */
@Component
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    /** SKIP LOCKED: operação recebendo evento agora fica para a próxima rodada, sem esperar. */
    private static final String OPERATIONS_SQL = """
            WITH old AS (
                SELECT id, project_id, correlation_id FROM operations
                WHERE last_event_at < ?
                ORDER BY last_event_at
                LIMIT ?
                FOR UPDATE SKIP LOCKED
            ), removed_events AS (
                DELETE FROM events e USING old
                WHERE e.project_id = old.project_id AND e.correlation_id = old.correlation_id
            )
            DELETE FROM operations WHERE id IN (SELECT id FROM old)
            """;

    private static final String UNCORRELATED_EVENTS_SQL = """
            DELETE FROM events WHERE id IN (
                SELECT id FROM events WHERE correlation_id IS NULL AND received_at < ? LIMIT ?)
            """;

    private static final String REJECTED_SQL = """
            DELETE FROM rejected_events WHERE id IN (
                SELECT id FROM rejected_events WHERE received_at < ? LIMIT ?)
            """;

    private static final String DELIVERIES_SQL = """
            DELETE FROM github_deliveries WHERE delivery_id IN (
                SELECT delivery_id FROM github_deliveries WHERE received_at < ? LIMIT ?)
            """;

    private static final String SESSIONS_SQL = """
            DELETE FROM sessions WHERE id IN (SELECT id FROM sessions WHERE expires_at < ? LIMIT ?)
            """;

    private static final String ACCOUNT_TOKENS_SQL = """
            DELETE FROM account_tokens WHERE id IN (SELECT id FROM account_tokens WHERE expires_at < ? LIMIT ?)
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final boolean enabled;
    private final Duration events;
    private final Duration rejected;
    private final int batchSize;

    public RetentionJob(JdbcTemplate jdbc, TransactionTemplate transaction,
                        @Value("${devguard.retention.enabled:true}") boolean enabled,
                        @Value("${devguard.retention.events-days:90}") int eventsDays,
                        @Value("${devguard.retention.rejected-days:30}") int rejectedDays,
                        @Value("${devguard.retention.batch-size:5000}") int batchSize) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.enabled = enabled;
        this.events = Duration.ofDays(eventsDays);
        this.rejected = Duration.ofDays(rejectedDays);
        this.batchSize = batchSize;
    }

    @Scheduled(cron = "${devguard.retention.cron:0 17 3 * * *}", zone = "${devguard.retention.zone:America/Sao_Paulo}")
    public void scheduledRun() {
        if (!enabled) {
            return;
        }
        try {
            Map<String, Integer> removed = runOnce(Instant.now());
            if (removed.values().stream().anyMatch(n -> n > 0)) {
                log.info("Retenção: linhas apagadas {}", removed);
            }
        } catch (RuntimeException e) {
            log.error("Retenção: falha (tenta de novo amanhã)", e);
        }
    }

    /** Público para os testes, que passam um "agora" no futuro em vez de esperar 90 dias. */
    public Map<String, Integer> runOnce(Instant now) {
        Map<String, Integer> removed = new LinkedHashMap<>();
        removed.put("operations", drain(OPERATIONS_SQL, now.minus(events)));
        removed.put("events", drain(UNCORRELATED_EVENTS_SQL, now.minus(events)));
        removed.put("rejected_events", drain(REJECTED_SQL, now.minus(rejected)));
        // O GitHub só reenvia entregas por alguns dias: 30 cobre com folga.
        removed.put("github_deliveries", drain(DELIVERIES_SQL, now.minus(Duration.ofDays(30))));
        // Sessão vencida não serve para nada; 30 dias depois some (dá tempo de investigar um acesso suspeito).
        removed.put("sessions", drain(SESSIONS_SQL, now.minus(Duration.ofDays(30))));
        removed.put("account_tokens", drain(ACCOUNT_TOKENS_SQL, now.minus(Duration.ofDays(7))));
        return removed;
    }

    private int drain(String sql, Instant cutoff) {
        int total = 0;
        int batch;
        do {
            Integer deleted = transaction.execute(tx -> jdbc.update(sql, Timestamp.from(cutoff), batchSize));
            batch = deleted == null ? 0 : deleted;
            total += batch;
        } while (batch == batchSize);
        return total;
    }
}
