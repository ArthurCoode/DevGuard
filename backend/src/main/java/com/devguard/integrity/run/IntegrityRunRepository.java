package com.devguard.integrity.run;

import com.devguard.integrity.rule.IntegrityRuleRepository.RuleRow;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Execuções das regras (spec 7.5). JDBC puro, como o resto do módulo de integridade. */
@Repository
public class IntegrityRunRepository {

    public enum Trigger { SCHEDULED, MANUAL }

    public enum RunStatus { RUNNING, SUCCEEDED, FAILED }

    public record RunRow(UUID id, UUID ruleId, Trigger trigger, UUID triggeredByUserId, RunStatus status,
                         String leftSourceLabel, String rightSourceLabel, Instant startedAt, Instant finishedAt,
                         Integer leftRows, Integer rightRows, Integer analyzed, Integer valid, Integer skipped,
                         Integer divergences, Integer newDivergences, Integer reappeared, Integer cleared,
                         boolean truncated, String error) {
    }

    /** Números de uma execução bem-sucedida. */
    public record RunStats(int leftRows, int rightRows, int analyzed, int valid, int skipped, int divergences,
                           int newDivergences, int reappeared, int cleared, boolean truncated) {
    }

    /**
     * Regras vencidas. FOR UPDATE SKIP LOCKED: com a API em vários servidores,
     * cada um pega regras diferentes (mesmo padrão do job de sequências).
     */
    private static final String DUE_SQL = """
            SELECT id FROM integrity_rules
            WHERE enabled AND next_run_at <= now()
            ORDER BY next_run_at
            LIMIT ?
            FOR UPDATE SKIP LOCKED
            """;

    /**
     * ON CONFLICT no índice PARCIAL ux_integrity_runs_one_running: se já existe
     * execução RUNNING dessa regra, o INSERT não faz nada e não volta id.
     *
     * Por que não deixar estourar a DuplicateKeyException? No PostgreSQL, um
     * erro dentro da transação a deixa "abortada": tudo o que viesse depois
     * (as outras regras do lote) falharia junto. ON CONFLICT DO NOTHING não é
     * erro, então o lote segue.
     */
    private static final String START_SQL = """
            INSERT INTO integrity_runs (organization_id, project_id, rule_id, trigger, triggered_by_user_id, status,
                                        left_source_label, right_source_label)
            VALUES (?, ?, ?, ?, ?, 'RUNNING', ?, ?)
            ON CONFLICT (rule_id) WHERE status = 'RUNNING' DO NOTHING
            RETURNING id
            """;

    private final JdbcTemplate jdbc;

    public IntegrityRunRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Trava e devolve até {@code limit} regras vencidas. Precisa rodar dentro de uma transação. */
    public List<UUID> lockDueRules(int limit) {
        return jdbc.queryForList(DUE_SQL, UUID.class, limit);
    }

    /**
     * Agenda a PRÓXIMA execução já ao reivindicar a regra (antes de rodar).
     * Se o servidor cair no meio, a regra não fica "vencida para sempre"
     * sendo pega em loop: ela volta no próximo horário normal.
     */
    public void scheduleNext(UUID ruleId) {
        jdbc.update("""
                UPDATE integrity_rules
                SET next_run_at = now() + make_interval(mins => frequency_minutes)
                WHERE id = ?
                """, ruleId);
    }

    /** Registra o início. Vazio = já existe uma execução em andamento dessa regra. */
    public Optional<UUID> start(RuleRow rule, Trigger trigger, UUID userId) {
        return jdbc.query(START_SQL, (rs, i) -> rs.getObject(1, UUID.class),
                        rule.organizationId(), rule.projectId(), rule.id(), trigger.name(), userId,
                        label(rule.leftSourceName(), rule.leftSourceType().name(), rule.leftTable()),
                        label(rule.rightSourceName(), rule.rightSourceType().name(), rule.rightTable()))
                .stream().findFirst();
    }

    public void finishSuccess(UUID runId, UUID ruleId, RunStats stats) {
        jdbc.update("""
                UPDATE integrity_runs
                SET status = 'SUCCEEDED', finished_at = now(), left_rows = ?, right_rows = ?, analyzed = ?, valid = ?,
                    skipped = ?, divergences = ?, new_divergences = ?, reappeared = ?, cleared = ?, truncated = ?
                WHERE id = ?
                """, stats.leftRows(), stats.rightRows(), stats.analyzed(), stats.valid(), stats.skipped(),
                stats.divergences(), stats.newDivergences(), stats.reappeared(), stats.cleared(), stats.truncated(),
                runId);
        touchRule(ruleId);
    }

    public void finishFailure(UUID runId, UUID ruleId, String error) {
        String message = error == null || error.isBlank() ? "Erro desconhecido." : error;
        jdbc.update("""
                UPDATE integrity_runs SET status = 'FAILED', finished_at = now(), error = ?
                WHERE id = ? AND status = 'RUNNING'
                """, truncate(message, 1000), runId);
        touchRule(ruleId);
    }

    /**
     * Execução RUNNING há mais de {@code minutes} minutos = o processo morreu
     * no meio (deploy, queda). Sem isso, o índice "uma execução por vez"
     * bloquearia a regra para sempre.
     */
    public int failStale(int minutes) {
        return jdbc.update("""
                UPDATE integrity_runs
                SET status = 'FAILED', finished_at = now(),
                    error = 'Execução interrompida antes de terminar (o servidor pode ter reiniciado).'
                WHERE status = 'RUNNING' AND started_at < now() - make_interval(mins => ?)
                """, minutes);
    }

    public Optional<RunRow> find(UUID runId) {
        return jdbc.query("SELECT * FROM integrity_runs WHERE id = ?", mapper(), runId).stream().findFirst();
    }

    public List<RunRow> findByRule(UUID ruleId, int limit) {
        return jdbc.query("SELECT * FROM integrity_runs WHERE rule_id = ? ORDER BY started_at DESC LIMIT ?",
                mapper(), ruleId, limit);
    }

    private void touchRule(UUID ruleId) {
        jdbc.update("UPDATE integrity_rules SET last_run_at = now() WHERE id = ?", ruleId);
    }

    /** "ERP (PostgreSQL) · public.orders" — a foto do que foi consultado. */
    static String label(String name, String type, String table) {
        String typeLabel = "POSTGRESQL".equals(type) ? "PostgreSQL" : type;
        return truncate(name + " (" + typeLabel + ")" + (table == null ? "" : " · " + table), 400);
    }

    static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }

    private static RowMapper<RunRow> mapper() {
        return (rs, i) -> new RunRow(
                rs.getObject("id", UUID.class),
                rs.getObject("rule_id", UUID.class),
                Trigger.valueOf(rs.getString("trigger")),
                rs.getObject("triggered_by_user_id", UUID.class),
                RunStatus.valueOf(rs.getString("status")),
                rs.getString("left_source_label"),
                rs.getString("right_source_label"),
                instant(rs, "started_at"),
                instant(rs, "finished_at"),
                integer(rs, "left_rows"),
                integer(rs, "right_rows"),
                integer(rs, "analyzed"),
                integer(rs, "valid"),
                integer(rs, "skipped"),
                integer(rs, "divergences"),
                integer(rs, "new_divergences"),
                integer(rs, "reappeared"),
                integer(rs, "cleared"),
                rs.getBoolean("truncated"),
                rs.getString("error"));
    }

    /** getInt devolveria 0 para NULL; aqui NULL ("não chegou a contar") é diferente de zero. */
    private static Integer integer(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, Integer.class);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
