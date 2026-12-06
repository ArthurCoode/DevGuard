package com.devguard.event.operation;

import com.devguard.event.operation.OperationViews.OperationDetail;
import com.devguard.event.operation.OperationViews.OperationFilter;
import com.devguard.event.operation.OperationViews.OperationSummary;
import com.devguard.event.operation.OperationViews.SequenceProgress;
import com.devguard.event.operation.TimelineBuilder.RawEvent;
import com.devguard.event.query.EventCursor;
import com.devguard.event.query.EventViews.Page;
import com.devguard.event.sequence.SequenceEvaluator;
import com.devguard.event.sequence.SequenceEvaluator.ExpectedStep;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Consulta de operações (spec 6.3 e 6.4). Todo membro (VIEWER ou acima) pode
 * ver operações e timelines — elas não expõem payloads.
 */
@Service
public class OperationQueryService {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 200;

    /** Uma timeline com milhares de etapas não cabe numa tela nem numa resposta razoável. */
    static final int MAX_TIMELINE_EVENTS = 500;

    private static final Set<String> SEQUENCE_STATUSES = Set.of("IN_PROGRESS", "COMPLETED", "COMPLETED_LATE", "STALLED");

    private static final String SUMMARY_SQL = """
            SELECT o.id, o.correlation_id, env.slug AS environment, o.first_event_at, o.last_event_at,
                   o.event_count, o.failure_count, o.last_event_name, o.last_event_source,
                   o.sequence_id, s.name AS sequence_name, o.sequence_status, o.missing_step
            FROM operations o
            JOIN environments env ON env.id = o.environment_id
            LEFT JOIN sequences s ON s.id = o.sequence_id
            WHERE o.organization_id = :organizationId AND o.project_id = :projectId
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;

    public OperationQueryService(NamedParameterJdbcTemplate jdbc, ProjectRepository projectRepository,
                                 OrganizationAccess access) {
        this.jdbc = jdbc;
        this.projectRepository = projectRepository;
        this.access = access;
    }

    public Page<OperationSummary> list(UUID organizationId, UUID userId, UUID projectId, OperationFilter filter) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);

        int limit = filter.limit() == null ? DEFAULT_LIMIT : Math.clamp(filter.limit(), 1, MAX_LIMIT);
        StringBuilder sql = new StringBuilder(SUMMARY_SQL);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("organizationId", organizationId)
                .addValue("projectId", projectId)
                .addValue("limit", limit + 1);

        if (filter.status() != null && !filter.status().isBlank()) {
            switch (filter.status().trim().toLowerCase(Locale.ROOT)) {
                case "failed" -> sql.append(" AND o.failure_count > 0");
                case "ok" -> sql.append(" AND o.failure_count = 0");
                default -> throw new BadRequestException("status: use 'ok' ou 'failed'.");
            }
        }
        if (filter.sequenceStatus() != null && !filter.sequenceStatus().isBlank()) {
            String sequenceStatus = filter.sequenceStatus().trim().toUpperCase(Locale.ROOT);
            if (!SEQUENCE_STATUSES.contains(sequenceStatus)) {
                throw new BadRequestException("sequenceStatus: use " + SEQUENCE_STATUSES + ".");
            }
            sql.append(" AND o.sequence_status = :sequenceStatus");
            params.addValue("sequenceStatus", sequenceStatus);
        }
        if (filter.environment() != null && !filter.environment().isBlank()) {
            sql.append(" AND env.slug = :environment");
            params.addValue("environment", filter.environment().trim());
        }
        if (filter.correlationId() != null && !filter.correlationId().isBlank()) {
            sql.append(" AND o.correlation_id = :correlationId");
            params.addValue("correlationId", filter.correlationId().trim());
        }
        if (filter.from() != null) {
            sql.append(" AND o.last_event_at >= :from");
            params.addValue("from", Timestamp.from(filter.from()));
        }
        if (filter.to() != null) {
            sql.append(" AND o.last_event_at < :to");
            params.addValue("to", Timestamp.from(filter.to()));
        }
        if (filter.cursor() != null && !filter.cursor().isBlank()) {
            // Mesmo formato de cursor dos eventos: (instante, id). Aqui o instante é last_event_at.
            EventCursor cursor = EventCursor.decode(filter.cursor())
                    .orElseThrow(() -> new BadRequestException("cursor inválido."));
            sql.append(" AND (o.last_event_at, o.id) < (:cursorAt, :cursorId)");
            params.addValue("cursorAt", Timestamp.from(cursor.receivedAt()));
            params.addValue("cursorId", cursor.id());
        }
        sql.append(" ORDER BY o.last_event_at DESC, o.id DESC LIMIT :limit");

        List<OperationSummary> rows = jdbc.query(sql.toString(), params, (rs, i) -> mapSummary(rs));
        if (rows.size() <= limit) {
            return new Page<>(rows, null);
        }
        List<OperationSummary> page = List.copyOf(rows.subList(0, limit));
        OperationSummary last = page.getLast();
        return new Page<>(page, new EventCursor(last.lastEventAt(), last.id()).encode());
    }

    public OperationDetail timeline(UUID organizationId, UUID userId, UUID projectId, UUID operationId) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("organizationId", organizationId)
                .addValue("projectId", projectId)
                .addValue("operationId", operationId);

        OperationSummary operation = jdbc.query(SUMMARY_SQL + " AND o.id = :operationId", params,
                        (rs, i) -> mapSummary(rs))
                .stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Operação não encontrada."));

        params.addValue("correlationId", operation.correlationId())
                .addValue("limit", MAX_TIMELINE_EVENTS + 1);
        List<RawEvent> events = jdbc.query("""
                SELECT id, external_id, name, source, status, error_message, occurred_at, received_at, duplicate_count
                FROM events
                WHERE organization_id = :organizationId AND project_id = :projectId
                  AND correlation_id = :correlationId
                ORDER BY occurred_at, received_at, id
                LIMIT :limit
                """, params, (rs, i) -> new RawEvent(
                rs.getObject("id", UUID.class),
                rs.getString("external_id"),
                rs.getString("name"),
                rs.getString("source"),
                rs.getString("status"),
                rs.getString("error_message"),
                instant(rs, "occurred_at"),
                instant(rs, "received_at"),
                rs.getInt("duplicate_count")));

        boolean truncated = events.size() > MAX_TIMELINE_EVENTS;
        List<RawEvent> shown = truncated ? events.subList(0, MAX_TIMELINE_EVENTS) : events;
        Instant now = Instant.now();

        return new OperationDetail(operation.id(), operation.correlationId(), operation.environment(),
                TimelineBuilder.build(shown, now), sequenceProgress(operation, events, now), truncated);
    }

    /**
     * Na tela de detalhe, o progresso é calculado NA HORA com o mesmo
     * SequenceEvaluator do job. Assim quem olha a timeline nunca vê um status
     * de até 30 s atrás. A listagem usa o valor gravado pelo job, que é o que
     * permite filtrar e paginar por status sem recalcular tudo.
     */
    private SequenceProgress sequenceProgress(OperationSummary operation, List<RawEvent> events, Instant now) {
        if (operation.sequenceId() == null) {
            return null;
        }
        List<ExpectedStep> steps = jdbc.query("""
                SELECT position, event_name, max_delay_seconds FROM sequence_steps
                WHERE sequence_id = :sequenceId ORDER BY position
                """, new MapSqlParameterSource("sequenceId", operation.sequenceId()),
                (rs, i) -> new ExpectedStep(rs.getInt("position"), rs.getString("event_name"),
                        rs.getInt("max_delay_seconds")));
        if (steps.isEmpty()) {
            return null;
        }

        Map<String, Instant> firstOccurrences = new HashMap<>();
        for (RawEvent event : events) {
            firstOccurrences.merge(event.name(), event.occurredAt(), (a, b) -> a.isBefore(b) ? a : b);
        }
        if (!firstOccurrences.containsKey(steps.getFirst().eventName())) {
            return null; // a sequência mudou e a operação ainda não foi reavaliada pelo job
        }
        return new SequenceProgress(operation.sequenceId(), operation.sequenceName(),
                SequenceEvaluator.evaluate(steps, firstOccurrences, now));
    }

    private static OperationSummary mapSummary(ResultSet rs) throws SQLException {
        Instant first = instant(rs, "first_event_at");
        Instant last = instant(rs, "last_event_at");
        int failures = rs.getInt("failure_count");
        return new OperationSummary(
                rs.getObject("id", UUID.class),
                rs.getString("correlation_id"),
                rs.getString("environment"),
                failures > 0 ? "FAILED" : "OK",
                first,
                last,
                Duration.between(first, last).toMillis(),
                rs.getInt("event_count"),
                failures,
                rs.getString("last_event_name"),
                rs.getString("last_event_source"),
                rs.getObject("sequence_id", UUID.class),
                rs.getString("sequence_name"),
                rs.getString("sequence_status"),
                rs.getString("missing_step"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }
}
