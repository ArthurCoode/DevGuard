package com.devguard.incident;

import com.devguard.incident.IncidentCorrelator.Active;
import com.devguard.incident.IncidentCorrelator.Status;
import com.devguard.integrity.run.DivergenceSync.Severity;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class IncidentRepository {

    public record IncidentRow(UUID id, UUID organizationId, UUID projectId, int number, String title, Status status,
                              Severity severity, boolean severityLocked, UUID assigneeId, String assigneeName,
                              Instant openedAt, Instant lastSignalAt, int signalCount, int activeSignals,
                              Instant acknowledgedAt, Instant mitigatedAt, Instant resolvedAt, UUID resolvedById,
                              String resolvedByName, String rootCause, String resolutionSummary) {
    }

    /**
     * active = o problema que o sinal aponta AINDA está acontecendo. Não é uma
     * coluna gravada: é CALCULADO na leitura a partir da origem. Assim não
     * existe "sincronizar" — se o alerta resolveu, o sinal fica inativo na
     * hora, sem nenhum job ou listener a mais para manter em dia.
     */
    public record SignalRow(UUID id, IncidentSignal.Kind kind, Severity severity, String title, Instant occurredAt,
                            UUID alertId, String alertType, UUID integrityRunId, UUID integrityRuleId,
                            String integrityRuleName, Integer divergenceCount, List<String> divergenceTypes,
                            boolean active) {
    }

    public record EventRow(UUID id, String action, UUID actorId, String actorName, Status fromStatus,
                           Status toStatus, String note, Instant createdAt) {
    }

    /** Filtros da lista (null = sem filtro). */
    public record Filter(List<Status> statuses, List<Severity> severities, UUID assigneeId, boolean unassigned,
                         Instant cursorOpenedAt, UUID cursorId) {
    }

    public record CountRow(Status status, Severity severity, boolean unassigned, long total) {
    }

    /** Médias em minutos (null = nenhum incidente no período). */
    public record Timings(Double meanMinutesToAcknowledge, Double meanMinutesToResolve, long resolvedInPeriod) {
    }

    /** Sinal ainda ativo? Uma expressão por tipo de origem. */
    private static final String ACTIVE_SIGNAL_SQL = """
            CASE s.kind
              WHEN 'ALERT' THEN EXISTS (SELECT 1 FROM alerts a WHERE a.id = s.alert_id AND a.status = 'OPEN')
              WHEN 'DIVERGENCES' THEN EXISTS (
                  SELECT 1 FROM divergences d
                  WHERE d.rule_id = s.integrity_rule_id AND d.still_present
                    AND d.status IN ('NEW', 'INVESTIGATING', 'ACKNOWLEDGED'))
              WHEN 'INTEGRITY_RUN_FAILED' THEN (
                  SELECT r.status = 'FAILED' FROM integrity_runs r
                  WHERE r.rule_id = s.integrity_rule_id ORDER BY r.started_at DESC LIMIT 1)
            END
            """;

    private static final String SELECT_INCIDENT = """
            SELECT i.*, a.name AS assignee_name, rb.name AS resolved_by_name,
                   (SELECT count(*) FROM incident_signals s WHERE s.incident_id = i.id AND COALESCE(%s, FALSE))
                       AS active_signals
            FROM incidents i
            LEFT JOIN users a ON a.id = i.assignee_user_id
            LEFT JOIN users rb ON rb.id = i.resolved_by_user_id
            """.formatted(ACTIVE_SIGNAL_SQL);

    private final JdbcTemplate jdbc;

    public IncidentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------- correlação

    /**
     * Trava a linha do PROJETO até o fim da transação. Sem isso, o job de
     * alertas e o motor de integridade, rodando ao mesmo tempo, poderiam os
     * dois "não achar incidente ativo" e abrir DOIS incidentes para o mesmo
     * problema. Com a trava, o segundo espera o primeiro terminar e já
     * encontra o incidente que ele abriu.
     */
    public void lockProject(UUID projectId) {
        jdbc.queryForObject("SELECT id FROM projects WHERE id = ? FOR UPDATE", UUID.class, projectId);
    }

    public Optional<Active> findActive(UUID projectId) {
        return jdbc.query("""
                        SELECT id, status, severity, severity_locked, last_signal_at
                        FROM incidents
                        WHERE project_id = ? AND status <> 'RESOLVED'
                        ORDER BY last_signal_at DESC
                        LIMIT 1
                        """, (rs, i) -> new Active(rs.getObject("id", UUID.class), Status.valueOf(rs.getString("status")),
                        Severity.valueOf(rs.getString("severity")), rs.getBoolean("severity_locked"),
                        instant(rs, "last_signal_at")), projectId)
                .stream().findFirst();
    }

    /** UPDATE ... RETURNING é atômico: dois incidentes simultâneos nunca recebem o mesmo número. */
    public int nextNumber(UUID projectId) {
        Integer number = jdbc.queryForObject(
                "UPDATE projects SET incident_seq = incident_seq + 1 WHERE id = ? RETURNING incident_seq",
                Integer.class, projectId);
        return number == null ? 1 : number;
    }

    public UUID insertIncident(IncidentSignal signal, int number) {
        return jdbc.queryForObject("""
                INSERT INTO incidents (organization_id, project_id, number, title, severity, opened_at, last_signal_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, UUID.class, signal.organizationId(), signal.projectId(), number, cut(signal.title(), 300),
                signal.severity().name(), Timestamp.from(signal.occurredAt()), Timestamp.from(signal.occurredAt()));
    }

    /** Devolve false se o mesmo alerta já estava no incidente (ON CONFLICT: não é erro, só não repete). */
    public boolean insertSignal(UUID incidentId, IncidentSignal signal) {
        int inserted = jdbc.execute((ConnectionCallback<Integer>) connection -> {
            Array types = connection.createArrayOf("text", signal.divergenceTypes().toArray());
            try (var statement = connection.prepareStatement("""
                    INSERT INTO incident_signals (incident_id, kind, alert_id, alert_type, integrity_run_id,
                                                  integrity_rule_id, divergence_count, divergence_types, severity,
                                                  title, occurred_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT ON CONSTRAINT uq_incident_signals_alert DO NOTHING
                    """)) {
                statement.setObject(1, incidentId);
                statement.setString(2, signal.kind().name());
                statement.setObject(3, signal.alertId());
                statement.setString(4, signal.alertType());
                statement.setObject(5, signal.integrityRunId());
                statement.setObject(6, signal.integrityRuleId());
                statement.setObject(7, signal.divergenceCount());
                statement.setArray(8, types);
                statement.setString(9, signal.severity().name());
                statement.setString(10, cut(signal.title(), 300));
                statement.setTimestamp(11, Timestamp.from(signal.occurredAt()));
                return statement.executeUpdate();
            }
        });
        if (inserted > 0) {
            jdbc.update("""
                    UPDATE incidents
                    SET signal_count = signal_count + 1, last_signal_at = GREATEST(last_signal_at, ?), updated_at = now()
                    WHERE id = ?
                    """, Timestamp.from(signal.occurredAt()), incidentId);
        }
        return inserted > 0;
    }

    public void raiseSeverity(UUID incidentId, Severity severity) {
        jdbc.update("UPDATE incidents SET severity = ?, updated_at = now() WHERE id = ?", severity.name(), incidentId);
    }

    /** MITIGATED que recebeu sinal novo volta para INVESTIGATING (a mitigação não segurou). */
    public void reopenFromMitigated(UUID incidentId) {
        jdbc.update("UPDATE incidents SET status = 'INVESTIGATING', updated_at = now() WHERE id = ? AND status = 'MITIGATED'",
                incidentId);
    }

    /**
     * created_at = clock_timestamp(), e NÃO o default now(). No PostgreSQL,
     * now() é a hora do INÍCIO da transação: todos os eventos gravados na
     * mesma transação (ex.: SIGNAL_ATTACHED + STATUS_CHANGED) teriam a MESMA
     * hora, e a ordem da linha do tempo viraria sorteio (desempate por UUID
     * aleatório). clock_timestamp() é a hora real de cada INSERT.
     */
    public void addEvent(UUID incidentId, UUID actorId, String action, Status from, Status to, String note) {
        jdbc.update("""
                INSERT INTO incident_events (incident_id, actor_user_id, action, from_status, to_status, note, created_at)
                VALUES (?, ?, ?, ?, ?, ?, clock_timestamp())
                """, incidentId, actorId, action, from == null ? null : from.name(), to == null ? null : to.name(),
                note);
    }

    // ---------------------------------------------------------------- leitura

    /** Devolve até limit+1 linhas: a sobra indica que existe próxima página. */
    public List<IncidentRow> list(UUID organizationId, UUID projectId, Filter filter, int limitPlusOne) {
        StringBuilder sql = new StringBuilder(SELECT_INCIDENT).append(" WHERE i.organization_id = ? AND i.project_id = ?");
        List<Object> args = new ArrayList<>(List.of(organizationId, projectId));
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            sql.append(" AND i.status = ANY (?)");
            args.add(filter.statuses().stream().map(Enum::name).toArray(String[]::new));
        }
        if (filter.severities() != null && !filter.severities().isEmpty()) {
            sql.append(" AND i.severity = ANY (?)");
            args.add(filter.severities().stream().map(Enum::name).toArray(String[]::new));
        }
        if (filter.unassigned()) {
            sql.append(" AND i.assignee_user_id IS NULL");
        } else if (filter.assigneeId() != null) {
            sql.append(" AND i.assignee_user_id = ?");
            args.add(filter.assigneeId());
        }
        if (filter.cursorOpenedAt() != null) {
            sql.append(" AND (i.opened_at, i.id) < (?, ?)");
            args.add(Timestamp.from(filter.cursorOpenedAt()));
            args.add(filter.cursorId());
        }
        sql.append(" ORDER BY i.opened_at DESC, i.id DESC LIMIT ?");
        args.add(limitPlusOne);
        return jdbc.query(sql.toString(), incidentMapper(), args.toArray());
    }

    public Optional<IncidentRow> find(UUID organizationId, UUID projectId, UUID incidentId) {
        return jdbc.query(SELECT_INCIDENT + " WHERE i.organization_id = ? AND i.project_id = ? AND i.id = ?",
                incidentMapper(), organizationId, projectId, incidentId).stream().findFirst();
    }

    public List<SignalRow> signals(UUID incidentId) {
        return jdbc.query("""
                SELECT s.*, r.name AS rule_name, COALESCE(%s, FALSE) AS active
                FROM incident_signals s
                LEFT JOIN integrity_rules r ON r.id = s.integrity_rule_id
                WHERE s.incident_id = ?
                ORDER BY s.occurred_at, s.id
                """.formatted(ACTIVE_SIGNAL_SQL), (rs, i) -> new SignalRow(
                rs.getObject("id", UUID.class),
                IncidentSignal.Kind.valueOf(rs.getString("kind")),
                Severity.valueOf(rs.getString("severity")),
                rs.getString("title"),
                instant(rs, "occurred_at"),
                rs.getObject("alert_id", UUID.class),
                rs.getString("alert_type"),
                rs.getObject("integrity_run_id", UUID.class),
                rs.getObject("integrity_rule_id", UUID.class),
                rs.getString("rule_name"),
                rs.getObject("divergence_count", Integer.class),
                textArray(rs, "divergence_types"),
                rs.getBoolean("active")), incidentId);
    }

    public List<EventRow> events(UUID incidentId) {
        return jdbc.query("""
                SELECT e.*, u.name AS actor_name
                FROM incident_events e
                LEFT JOIN users u ON u.id = e.actor_user_id
                WHERE e.incident_id = ?
                ORDER BY e.created_at, e.id
                """, (rs, i) -> new EventRow(
                rs.getObject("id", UUID.class),
                rs.getString("action"),
                rs.getObject("actor_user_id", UUID.class),
                rs.getString("actor_name"),
                status(rs.getString("from_status")),
                status(rs.getString("to_status")),
                rs.getString("note"),
                instant(rs, "created_at")), incidentId);
    }

    // ---------------------------------------------------------- ações humanas

    /** Trava a linha do incidente (mesmo motivo do FOR UPDATE nas divergências: duas pessoas ao mesmo tempo). */
    public Optional<Status> lockStatus(UUID organizationId, UUID projectId, UUID incidentId) {
        return jdbc.query("""
                        SELECT status FROM incidents
                        WHERE organization_id = ? AND project_id = ? AND id = ?
                        FOR UPDATE
                        """, (rs, i) -> Status.valueOf(rs.getString(1)), organizationId, projectId, incidentId)
                .stream().findFirst();
    }

    /**
     * Marcos do ciclo de vida, gravados UMA vez (COALESCE mantém o primeiro):
     *   acknowledged_at: primeira saída de OPEN (alguém assumiu) -> base do MTTA;
     *   mitigated_at:    primeira vez MITIGATED;
     *   resolved_at:     ao resolver (limpo se reabrir) -> base do MTTR.
     * Causa raiz e resumo ficam gravados mesmo se reabrir: são história.
     */
    public void changeStatus(UUID incidentId, Status target, UUID userId, String rootCause, String resolutionSummary) {
        boolean resolving = target == Status.RESOLVED;
        jdbc.update("""
                UPDATE incidents
                SET status = ?,
                    acknowledged_at = CASE WHEN ? THEN COALESCE(acknowledged_at, now()) ELSE acknowledged_at END,
                    mitigated_at = CASE WHEN ? THEN COALESCE(mitigated_at, now()) ELSE mitigated_at END,
                    resolved_at = CASE WHEN ? THEN now() ELSE NULL END,
                    resolved_by_user_id = CASE WHEN ? THEN ?::uuid ELSE NULL END,
                    root_cause = CASE WHEN ? THEN ? ELSE root_cause END,
                    resolution_summary = CASE WHEN ? THEN ? ELSE resolution_summary END,
                    updated_at = now()
                WHERE id = ?
                """, target.name(), target != Status.OPEN, target == Status.MITIGATED, resolving, resolving, userId,
                resolving, rootCause, resolving, resolutionSummary, incidentId);
    }

    public void changeAssignee(UUID incidentId, UUID assigneeId) {
        jdbc.update("UPDATE incidents SET assignee_user_id = ?, updated_at = now() WHERE id = ?", assigneeId, incidentId);
    }

    /** Ajuste humano TRAVA a gravidade: sinais novos não sobem mais sozinhos. */
    public void changeSeverity(UUID incidentId, Severity severity) {
        jdbc.update("UPDATE incidents SET severity = ?, severity_locked = TRUE, updated_at = now() WHERE id = ?",
                severity.name(), incidentId);
    }

    // ------------------------------------------------------------------ resumo

    public List<CountRow> counts(UUID organizationId, UUID projectId) {
        return jdbc.query("""
                SELECT status, severity, assignee_user_id IS NULL AS unassigned, count(*) AS total
                FROM incidents
                WHERE organization_id = ? AND project_id = ?
                GROUP BY status, severity, assignee_user_id IS NULL
                """, (rs, i) -> new CountRow(Status.valueOf(rs.getString("status")),
                Severity.valueOf(rs.getString("severity")), rs.getBoolean("unassigned"), rs.getLong("total")),
                organizationId, projectId);
    }

    /**
     * MTTA (tempo médio até alguém assumir) e MTTR (tempo médio até resolver),
     * nos incidentes ABERTOS nos últimos {days} dias. São as duas métricas
     * clássicas de resposta a incidentes: mostram se a equipe está
     * melhorando, e não só "quantos problemas tivemos".
     */
    public Timings timings(UUID organizationId, UUID projectId, int days) {
        return jdbc.queryForObject("""
                SELECT (avg(EXTRACT(EPOCH FROM acknowledged_at - opened_at)) / 60)::float8 AS mtta,
                       (avg(EXTRACT(EPOCH FROM resolved_at - opened_at)) / 60)::float8 AS mttr,
                       count(resolved_at) AS resolved
                FROM incidents
                WHERE organization_id = ? AND project_id = ? AND opened_at >= now() - make_interval(days => ?)
                """, (rs, i) -> new Timings(rs.getObject("mtta", Double.class), rs.getObject("mttr", Double.class),
                rs.getLong("resolved")), organizationId, projectId, days);
    }

    // ------------------------------------------------------------------ apoio

    private static RowMapper<IncidentRow> incidentMapper() {
        return (rs, i) -> new IncidentRow(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getObject("project_id", UUID.class),
                rs.getInt("number"),
                rs.getString("title"),
                Status.valueOf(rs.getString("status")),
                Severity.valueOf(rs.getString("severity")),
                rs.getBoolean("severity_locked"),
                rs.getObject("assignee_user_id", UUID.class),
                rs.getString("assignee_name"),
                instant(rs, "opened_at"),
                instant(rs, "last_signal_at"),
                rs.getInt("signal_count"),
                rs.getInt("active_signals"),
                instant(rs, "acknowledged_at"),
                instant(rs, "mitigated_at"),
                instant(rs, "resolved_at"),
                rs.getObject("resolved_by_user_id", UUID.class),
                rs.getString("resolved_by_name"),
                rs.getString("root_cause"),
                rs.getString("resolution_summary"));
    }

    private static List<String> textArray(ResultSet rs, String column) throws SQLException {
        Array array = rs.getArray(column);
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }

    private static Status status(String value) {
        return value == null ? null : Status.valueOf(value);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
