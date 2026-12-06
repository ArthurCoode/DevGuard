package com.devguard.integrity.run;

import com.devguard.integrity.rule.IntegrityComparator.Finding;
import com.devguard.integrity.rule.IntegrityComparator.FindingType;
import com.devguard.integrity.rule.IntegrityRuleRepository.RuleRow;
import com.devguard.integrity.run.DivergenceSync.Existing;
import com.devguard.integrity.run.DivergenceSync.Insert;
import com.devguard.integrity.run.DivergenceSync.Plan;
import com.devguard.integrity.run.DivergenceSync.Reappear;
import com.devguard.integrity.run.DivergenceSync.Refresh;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.integrity.run.DivergenceSync.Status;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Divergências e o histórico delas. Aplica no banco o plano do DivergenceSync.
 *
 * Tudo em batchUpdate: uma execução pode ter milhares de achados, e mandar um
 * UPDATE por vez seria milhares de idas e voltas ao banco.
 */
@Repository
public class DivergenceRepository {

    public record DivergenceRow(UUID id, UUID ruleId, String ruleName, FindingType type, Severity severity,
                                String recordKey, String field, String leftValue, String rightValue, String message,
                                Status status, UUID assigneeUserId, boolean stillPresent, Instant firstSeenAt,
                                Instant lastSeenAt, Instant clearedAt, int occurrenceCount) {
    }

    /** Filtros da listagem (null = sem filtro). */
    public record Filter(UUID ruleId, Status status, Boolean stillPresent) {
    }

    private final JdbcTemplate jdbc;

    public DivergenceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Existing> loadExisting(UUID ruleId) {
        Map<String, Existing> existing = new HashMap<>();
        jdbc.query("SELECT id, fingerprint, status, still_present FROM divergences WHERE rule_id = ?", rs -> {
            existing.put(rs.getString("fingerprint"), new Existing(rs.getObject("id", UUID.class),
                    Status.valueOf(rs.getString("status")), rs.getBoolean("still_present")));
        }, ruleId);
        return existing;
    }

    /** Executa o plano. Chamado dentro da transação do IntegrityRunner. */
    public void apply(Plan plan, RuleRow rule, UUID runId) {
        insert(plan.inserts(), rule, runId);
        refresh(plan.refreshes(), runId);
        reappear(plan.reappeared(), runId);
        clear(plan.cleared());
    }

    private void insert(List<Insert> inserts, RuleRow rule, UUID runId) {
        List<Object[]> rows = new ArrayList<>();
        List<Object[]> events = new ArrayList<>();
        for (Insert insert : inserts) {
            // UUID gerado aqui (e não pelo banco): batchUpdate não devolve os ids
            // gerados, e precisamos deles para gravar o evento DETECTED.
            UUID id = UUID.randomUUID();
            Finding f = insert.finding();
            rows.add(new Object[]{id, rule.organizationId(), rule.projectId(), rule.id(), insert.fingerprint(),
                    f.type().name(), insert.severity().name(), cut(f.key(), 500), cut(f.field(), 300),
                    cut(f.leftValue(), 2000), cut(f.rightValue(), 2000), cut(f.message(), 1000), runId});
            events.add(new Object[]{id, "DETECTED", null, Status.NEW.name()});
        }
        jdbc.batchUpdate("""
                INSERT INTO divergences (id, organization_id, project_id, rule_id, fingerprint, type, severity,
                                         record_key, field, left_value, right_value, message, last_run_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, rows);
        insertEvents(events);
    }

    /** Continua presente: atualiza valores (podem ter mudado), última vez vista e contagem. */
    private void refresh(List<Refresh> refreshes, UUID runId) {
        List<Object[]> rows = new ArrayList<>();
        for (Refresh refresh : refreshes) {
            Finding f = refresh.finding();
            rows.add(new Object[]{cut(f.leftValue(), 2000), cut(f.rightValue(), 2000), cut(f.message(), 1000), runId,
                    refresh.id()});
        }
        jdbc.batchUpdate("""
                UPDATE divergences
                SET left_value = ?, right_value = ?, message = ?, last_run_id = ?, last_seen_at = now(),
                    occurrence_count = occurrence_count + 1, still_present = TRUE, cleared_at = NULL
                WHERE id = ?
                """, rows);
    }

    private void reappear(List<Reappear> reappeared, UUID runId) {
        List<Object[]> rows = new ArrayList<>();
        List<Object[]> events = new ArrayList<>();
        for (Reappear r : reappeared) {
            Finding f = r.finding();
            rows.add(new Object[]{cut(f.leftValue(), 2000), cut(f.rightValue(), 2000), cut(f.message(), 1000), runId,
                    r.reopen(), r.id()});
            events.add(new Object[]{r.id(), "REAPPEARED", r.previousStatus().name(),
                    r.reopen() ? Status.NEW.name() : r.previousStatus().name()});
        }
        jdbc.batchUpdate("""
                UPDATE divergences
                SET left_value = ?, right_value = ?, message = ?, last_run_id = ?, last_seen_at = now(),
                    occurrence_count = occurrence_count + 1, still_present = TRUE, cleared_at = NULL,
                    status = CASE WHEN ? THEN 'NEW' ELSE status END, updated_at = now()
                WHERE id = ?
                """, rows);
        insertEvents(events);
    }

    private void clear(List<UUID> cleared) {
        List<Object[]> rows = new ArrayList<>();
        List<Object[]> events = new ArrayList<>();
        for (UUID id : cleared) {
            rows.add(new Object[]{id});
            events.add(new Object[]{id, "CLEARED", null, null});
        }
        jdbc.batchUpdate("UPDATE divergences SET still_present = FALSE, cleared_at = now() WHERE id = ?", rows);
        insertEvents(events);
    }

    /** actor_user_id NULL: quem fez foi a própria DevGuard. */
    private void insertEvents(List<Object[]> events) {
        jdbc.batchUpdate("""
                INSERT INTO divergence_events (divergence_id, action, from_status, to_status)
                VALUES (?, ?, ?, ?)
                """, events);
    }

    // ----------------------------------------------------------------- leitura

    public List<DivergenceRow> list(UUID organizationId, UUID projectId, Filter filter, int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT d.*, r.name AS rule_name
                FROM divergences d
                JOIN integrity_rules r ON r.id = d.rule_id
                WHERE d.organization_id = ? AND d.project_id = ?
                """);
        List<Object> args = new ArrayList<>(List.of(organizationId, projectId));
        if (filter.ruleId() != null) {
            sql.append(" AND d.rule_id = ?");
            args.add(filter.ruleId());
        }
        if (filter.status() != null) {
            sql.append(" AND d.status = ?");
            args.add(filter.status().name());
        }
        if (filter.stillPresent() != null) {
            sql.append(" AND d.still_present = ?");
            args.add(filter.stillPresent());
        }
        sql.append(" ORDER BY d.last_seen_at DESC, d.id DESC LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(), mapper(), args.toArray());
    }

    private static RowMapper<DivergenceRow> mapper() {
        return (rs, i) -> new DivergenceRow(
                rs.getObject("id", UUID.class),
                rs.getObject("rule_id", UUID.class),
                rs.getString("rule_name"),
                FindingType.valueOf(rs.getString("type")),
                Severity.valueOf(rs.getString("severity")),
                rs.getString("record_key"),
                rs.getString("field"),
                rs.getString("left_value"),
                rs.getString("right_value"),
                rs.getString("message"),
                Status.valueOf(rs.getString("status")),
                rs.getObject("assignee_user_id", UUID.class),
                rs.getBoolean("still_present"),
                instant(rs, "first_seen_at"),
                instant(rs, "last_seen_at"),
                instant(rs, "cleared_at"),
                rs.getInt("occurrence_count"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    /** As colunas têm limite: um valor gigante numa célula não pode derrubar a execução inteira. */
    static String cut(String value, int max) {
        return IntegrityRunRepository.truncate(value, max);
    }
}
