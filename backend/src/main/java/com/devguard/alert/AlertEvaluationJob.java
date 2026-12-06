package com.devguard.alert;

import com.devguard.alert.AlertMetrics.Measurement;
import com.devguard.alert.AlertPolicy.Decision;
import com.devguard.alert.AlertPolicy.Type;
import com.devguard.alert.AlertStateChanged.Transition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Avalia as regras de alerta de tempos em tempos e mantém o ciclo de vida
 * de cada alerta: OPEN -> (continua aberto) -> RESOLVED.
 *
 * O fluxo de cada regra:
 *   1. AlertMetrics mede o número na janela;
 *   2. AlertPolicy diz se está disparando e o que fazer (OPEN, KEEP_OPEN, RESOLVE, NONE);
 *   3. aqui aplicamos a decisão no banco;
 *   4. só nas TRANSIÇÕES (abriu / resolveu) publicamos AlertStateChanged.
 *      KEEP_OPEN não notifica: é isso que evita a "tempestade de alertas".
 *
 * Mesmo padrão do SequenceEvaluationJob: lote + FOR UPDATE SKIP LOCKED,
 * então várias instâncias da API podem rodar o job ao mesmo tempo.
 */
@Component
public class AlertEvaluationJob {

    private static final Logger log = LoggerFactory.getLogger(AlertEvaluationJob.class);

    static final int BATCH_SIZE = 100;

    /**
     * "last_evaluated_at < início da rodada" garante que, dentro de UMA rodada,
     * cada regra é avaliada uma vez só — sem isso, o laço de lotes voltaria a
     * pegar regras recém-avaliadas e nunca terminaria.
     */
    private static final String RULES_SQL = """
            SELECT r.id, r.organization_id, r.project_id, r.name, r.type, r.threshold, r.window_minutes,
                   r.created_at, p.name AS project_name
            FROM alert_rules r
            JOIN projects p ON p.id = r.project_id
            WHERE r.enabled AND (r.last_evaluated_at IS NULL OR r.last_evaluated_at < ?)
            ORDER BY r.last_evaluated_at NULLS FIRST
            LIMIT ?
            FOR UPDATE OF r SKIP LOCKED
            """;

    private static final String OPEN_ALERT_SQL = """
            SELECT id FROM alerts WHERE rule_id = ? AND status = 'OPEN'
            """;

    private static final String INSERT_ALERT_SQL = """
            INSERT INTO alerts (organization_id, project_id, rule_id, type, status, title, details,
                                opened_at, last_seen_at)
            VALUES (?, ?, ?, ?, 'OPEN', ?, ?::jsonb, ?, ?)
            RETURNING id
            """;

    private static final String KEEP_OPEN_SQL = """
            UPDATE alerts
            SET last_seen_at = ?, occurrence_count = occurrence_count + 1, title = ?, details = ?::jsonb
            WHERE id = ?
            """;

    private static final String RESOLVE_SQL = """
            UPDATE alerts SET status = 'RESOLVED', resolved_at = ? WHERE id = ?
            RETURNING title
            """;

    private static final String MARK_EVALUATED_SQL = """
            UPDATE alert_rules SET last_evaluated_at = ? WHERE id = ?
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final AlertMetrics metrics;
    private final ApplicationEventPublisher events;
    private final ObjectMapper objectMapper;

    public AlertEvaluationJob(JdbcTemplate jdbc, TransactionTemplate transaction, AlertMetrics metrics,
                              ApplicationEventPublisher events, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.metrics = metrics;
        this.events = events;
        this.objectMapper = objectMapper;
    }

    record RuleRow(UUID id, UUID organizationId, UUID projectId, String name, Type type, int threshold,
                   int windowMinutes, Instant createdAt, String projectName) {
    }

    @Scheduled(initialDelayString = "${devguard.alerts.initial-delay-ms:15000}",
            fixedDelayString = "${devguard.alerts.interval-ms:60000}")
    public void scheduledRun() {
        Instant roundStart = Instant.now();
        int total = 0;
        int processed;
        do {
            processed = runOnce(roundStart);
            total += processed;
        } while (processed == BATCH_SIZE);
        if (total > 0) {
            log.debug("Alertas: {} regra(s) avaliada(s)", total);
        }
    }

    /** Uma rodada completa "agora". Público para os testes. */
    public int runOnce() {
        Instant now = Instant.now();
        int total = 0;
        int processed;
        do {
            processed = runOnce(now);
            total += processed;
        } while (processed == BATCH_SIZE);
        return total;
    }

    /** Avalia UM lote numa transação. */
    int runOnce(Instant now) {
        Integer processed = transaction.execute(tx -> {
            List<RuleRow> rules = jdbc.query(RULES_SQL, (rs, i) -> new RuleRow(
                    rs.getObject("id", UUID.class),
                    rs.getObject("organization_id", UUID.class),
                    rs.getObject("project_id", UUID.class),
                    rs.getString("name"),
                    Type.valueOf(rs.getString("type")),
                    rs.getInt("threshold"),
                    rs.getInt("window_minutes"),
                    rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                    rs.getString("project_name")), Timestamp.from(now), BATCH_SIZE);

            for (RuleRow rule : rules) {
                evaluate(rule, now);
                jdbc.update(MARK_EVALUATED_SQL, Timestamp.from(now), rule.id());
            }
            return rules.size();
        });
        return processed == null ? 0 : processed;
    }

    private void evaluate(RuleRow rule, Instant now) {
        Measurement measurement = metrics.measure(rule.type(), rule.projectId(), rule.windowMinutes(), now);
        boolean firing = AlertPolicy.isFiring(rule.type(), measurement.value(), rule.threshold())
                && !inWarmUp(rule, now);

        UUID openAlertId = jdbc.query(OPEN_ALERT_SQL,
                rs -> rs.next() ? rs.getObject("id", UUID.class) : null, rule.id());
        Decision decision = AlertPolicy.decide(firing, openAlertId != null);
        String title = AlertPolicy.title(rule.type(), measurement.value(), rule.windowMinutes(), rule.projectName());
        Timestamp at = Timestamp.from(now);

        switch (decision) {
            case OPEN -> {
                UUID alertId = jdbc.queryForObject(INSERT_ALERT_SQL, UUID.class,
                        rule.organizationId(), rule.projectId(), rule.id(), rule.type().name(), title,
                        objectMapper.writeValueAsString(measurement.details()), at, at);
                publish(Transition.OPENED, alertId, rule, title, now);
            }
            case KEEP_OPEN -> jdbc.update(KEEP_OPEN_SQL, at, title,
                    objectMapper.writeValueAsString(measurement.details()), openAlertId);
            case RESOLVE -> {
                // No e-mail de resolução vai o título de quando o problema estava
                // acontecendo ("3 operações paradas..."), não o de agora ("0 operações...").
                String openedTitle = jdbc.queryForObject(RESOLVE_SQL, String.class, at, openAlertId);
                publish(Transition.RESOLVED, openAlertId, rule, openedTitle, now);
            }
            case NONE -> {
                // nada acontecendo e nada aberto: segue a vida
            }
        }
    }

    /**
     * "Nenhum evento em 30 minutos" não pode disparar no minuto em que a regra
     * foi criada: ainda não deu tempo de nada chegar. A regra só vale depois
     * de existir há pelo menos uma janela inteira.
     */
    static boolean inWarmUp(RuleRow rule, Instant now) {
        return rule.type() == Type.NO_EVENTS
                && rule.createdAt().isAfter(now.minusSeconds(rule.windowMinutes() * 60L));
    }

    /**
     * publishEvent dentro da transação: o listener de e-mail usa
     * @TransactionalEventListener(AFTER_COMMIT), então só envia DEPOIS do
     * COMMIT. Se a transação der rollback, ninguém recebe e-mail de um
     * alerta que não existe no banco.
     */
    private void publish(Transition transition, UUID alertId, RuleRow rule, String title, Instant now) {
        events.publishEvent(new AlertStateChanged(transition, alertId, rule.organizationId(), rule.projectId(),
                rule.projectName(), rule.name(), rule.type(), title, now));
    }
}
