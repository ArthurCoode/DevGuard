package com.devguard.integrity.divergence;

import com.devguard.integrity.rule.IntegrityComparator.FindingType;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.integrity.run.DivergenceSync.Status;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Lado "gente" das divergências: consultas da tela e as ações humanas
 * (status, responsável, gravidade, comentários). O lado "máquina" (o que o
 * motor grava a cada execução) fica em integrity.run.DivergenceRepository.
 *
 * Nome "Store" para não colidir com aquele repositório: dois Beans com o
 * mesmo nome simples de classe dariam conflito no Spring.
 */
@Repository
public class DivergenceStore {

    public record Row(UUID id, UUID ruleId, String ruleName, FindingType type, Severity severity, String recordKey,
                      String field, String leftValue, String rightValue, String message, Status status,
                      UUID assigneeId, String assigneeName, boolean stillPresent, Instant firstSeenAt,
                      Instant lastSeenAt, Instant clearedAt, int occurrenceCount, String resolutionNote,
                      UUID resolvedById, String resolvedByName, Instant resolvedAt, UUID lastRunId) {
    }

    public record EventRow(UUID id, String action, UUID actorId, String actorName, Status fromStatus,
                           Status toStatus, String note, Instant createdAt) {
    }

    /** null = sem filtro. assigneeId com unassigned=true não faz sentido; o serviço garante. */
    public record Filter(UUID ruleId, Set<Status> statuses, Set<Severity> severities, FindingType type,
                         UUID assigneeId, boolean unassigned, Boolean stillPresent, String recordKey,
                         DivergenceCursor cursor) {
    }

    private static final String SELECT = """
            SELECT d.*, r.name AS rule_name, a.name AS assignee_name, rb.name AS resolved_by_name
            FROM divergences d
            JOIN integrity_rules r ON r.id = d.rule_id
            LEFT JOIN users a ON a.id = d.assignee_user_id
            LEFT JOIN users rb ON rb.id = d.resolved_by_user_id
            """;

    private final JdbcTemplate jdbc;

    public DivergenceStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ----------------------------------------------------------------- leitura

    /** Devolve até limit+1 linhas: a sobra indica que existe próxima página. */
    public List<Row> list(UUID organizationId, UUID projectId, Filter filter, int limitPlusOne) {
        StringBuilder sql = new StringBuilder(SELECT).append(" WHERE d.organization_id = ? AND d.project_id = ?");
        List<Object> args = new ArrayList<>(List.of(organizationId, projectId));
        if (filter.ruleId() != null) {
            sql.append(" AND d.rule_id = ?");
            args.add(filter.ruleId());
        }
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            sql.append(" AND d.status IN (").append(placeholders(filter.statuses().size())).append(')');
            filter.statuses().forEach(status -> args.add(status.name()));
        }
        if (filter.severities() != null && !filter.severities().isEmpty()) {
            sql.append(" AND d.severity IN (").append(placeholders(filter.severities().size())).append(')');
            filter.severities().forEach(severity -> args.add(severity.name()));
        }
        if (filter.type() != null) {
            sql.append(" AND d.type = ?");
            args.add(filter.type().name());
        }
        if (filter.unassigned()) {
            sql.append(" AND d.assignee_user_id IS NULL");
        } else if (filter.assigneeId() != null) {
            sql.append(" AND d.assignee_user_id = ?");
            args.add(filter.assigneeId());
        }
        if (filter.stillPresent() != null) {
            sql.append(" AND d.still_present = ?");
            args.add(filter.stillPresent());
        }
        if (filter.recordKey() != null) {
            sql.append(" AND d.record_key = ?");
            args.add(filter.recordKey());
        }
        if (filter.cursor() != null) {
            // Comparação de TUPLAS: "vem depois do cursor na ordem decrescente".
            sql.append(" AND (d.last_seen_at, d.id) < (?, ?)");
            args.add(Timestamp.from(filter.cursor().lastSeenAt()));
            args.add(filter.cursor().id());
        }
        sql.append(" ORDER BY d.last_seen_at DESC, d.id DESC LIMIT ?");
        args.add(limitPlusOne);
        return jdbc.query(sql.toString(), mapper(), args.toArray());
    }

    public Optional<Row> find(UUID organizationId, UUID projectId, UUID id) {
        return jdbc.query(SELECT + " WHERE d.organization_id = ? AND d.project_id = ? AND d.id = ?", mapper(),
                organizationId, projectId, id).stream().findFirst();
    }

    /**
     * Trava a linha até o fim da transação (FOR UPDATE). Duas pessoas mudando
     * o status ao mesmo tempo, ou a pessoa e o motor de verificação: a segunda
     * espera a primeira terminar e lê o status JÁ atualizado. Sem isso, as
     * duas leriam "NEW" e o histórico diria duas vezes "NEW -> ...".
     */
    public Optional<Status> lockStatus(UUID organizationId, UUID projectId, UUID id) {
        return jdbc.query("""
                        SELECT status FROM divergences
                        WHERE organization_id = ? AND project_id = ? AND id = ?
                        FOR UPDATE
                        """, (rs, i) -> Status.valueOf(rs.getString(1)), organizationId, projectId, id)
                .stream().findFirst();
    }

    public List<EventRow> events(UUID divergenceId) {
        return jdbc.query("""
                SELECT e.*, u.name AS actor_name
                FROM divergence_events e
                LEFT JOIN users u ON u.id = e.actor_user_id
                WHERE e.divergence_id = ?
                ORDER BY e.created_at, e.id
                """, (rs, i) -> new EventRow(
                rs.getObject("id", UUID.class),
                rs.getString("action"),
                rs.getObject("actor_user_id", UUID.class),
                rs.getString("actor_name"),
                status(rs.getString("from_status")),
                status(rs.getString("to_status")),
                rs.getString("note"),
                instant(rs, "created_at")), divergenceId);
    }

    public record CountRow(Status status, Severity severity, boolean unassigned, boolean stillPresent, long total) {
    }

    /**
     * Uma consulta só, agrupando por status, gravidade, "tem responsável" e
     * "ainda presente". O serviço soma do jeito que a tela precisa. Melhor que
     * fazer uma contagem por pergunta (5 idas ao banco para um resumo).
     */
    public List<CountRow> counts(UUID organizationId, UUID projectId, UUID ruleId) {
        String sql = """
                SELECT status, severity, assignee_user_id IS NULL AS unassigned, still_present, count(*) AS total
                FROM divergences
                WHERE organization_id = ? AND project_id = ?
                """ + (ruleId == null ? "" : " AND rule_id = ?")
                + " GROUP BY status, severity, assignee_user_id IS NULL, still_present";
        Object[] args = ruleId == null ? new Object[]{organizationId, projectId}
                : new Object[]{organizationId, projectId, ruleId};
        return jdbc.query(sql, (rs, i) -> new CountRow(Status.valueOf(rs.getString("status")),
                Severity.valueOf(rs.getString("severity")), rs.getBoolean("unassigned"),
                rs.getBoolean("still_present"), rs.getLong("total")), args);
    }

    // ------------------------------------------------------------------ escrita

    /** Fechar (RESOLVED/IGNORED) grava quem e quando; reabrir limpa a resolução. */
    public void changeStatus(UUID id, Status target, String note, UUID userId, boolean closing) {
        jdbc.update("""
                UPDATE divergences
                SET status = ?,
                    resolution_note = CASE WHEN ? THEN ? ELSE NULL END,
                    resolved_at = CASE WHEN ? THEN now() ELSE NULL END,
                    resolved_by_user_id = CASE WHEN ? THEN ?::uuid ELSE NULL END,
                    updated_at = now()
                WHERE id = ?
                """, target.name(), closing, note, closing, closing, userId, id);
    }

    public void changeAssignee(UUID id, UUID assigneeId) {
        jdbc.update("UPDATE divergences SET assignee_user_id = ?, updated_at = now() WHERE id = ?", assigneeId, id);
    }

    public void changeSeverity(UUID id, Severity severity) {
        jdbc.update("UPDATE divergences SET severity = ?, updated_at = now() WHERE id = ?", severity.name(), id);
    }

    public void addEvent(UUID divergenceId, UUID actorId, String action, Status from, Status to, String note) {
        jdbc.update("""
                INSERT INTO divergence_events (divergence_id, actor_user_id, action, from_status, to_status, note)
                VALUES (?, ?, ?, ?, ?, ?)
                """, divergenceId, actorId, action, from == null ? null : from.name(), to == null ? null : to.name(),
                note);
    }

    // -------------------------------------------------------------------- apoio

    private static String placeholders(int count) {
        return IntStream.range(0, count).mapToObj(i -> "?").collect(Collectors.joining(", "));
    }

    private static RowMapper<Row> mapper() {
        return (rs, i) -> new Row(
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
                rs.getString("assignee_name"),
                rs.getBoolean("still_present"),
                instant(rs, "first_seen_at"),
                instant(rs, "last_seen_at"),
                instant(rs, "cleared_at"),
                rs.getInt("occurrence_count"),
                rs.getString("resolution_note"),
                rs.getObject("resolved_by_user_id", UUID.class),
                rs.getString("resolved_by_name"),
                instant(rs, "resolved_at"),
                rs.getObject("last_run_id", UUID.class));
    }

    private static Status status(String value) {
        return value == null ? null : Status.valueOf(value);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
