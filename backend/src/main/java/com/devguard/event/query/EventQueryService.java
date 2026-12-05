package com.devguard.event.query;

import com.devguard.event.ingest.EventStatus;
import com.devguard.event.query.EventViews.EventDetail;
import com.devguard.event.query.EventViews.EventFilter;
import com.devguard.event.query.EventViews.EventSummary;
import com.devguard.event.query.EventViews.Page;
import com.devguard.event.query.EventViews.RejectedEventView;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Consulta de eventos (spec 6.8). SQL direto, porque os filtros são dinâmicos
 * e a paginação por cursor usa comparação de tuplas — (a, b) < (x, y) —,
 * algo que o JPA expressa mal.
 *
 * Os valores entram SEMPRE como parâmetros nomeados (:name), nunca
 * concatenados no SQL. Concatenar texto do usuário em SQL é a porta de
 * entrada do SQL injection; com parâmetros, o banco trata o valor como dado,
 * nunca como comando. Só os TRECHOS fixos de SQL são concatenados.
 *
 * Permissões: listar = VIEWER; ver payload e rejeições = DEVELOPER (spec 6.8:
 * "consultar o payload original quando possuir permissão").
 */
@Service
public class EventQueryService {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 200;

    private static final String SUMMARY_COLUMNS = """
            e.id, e.external_id, e.name, e.source, env.slug AS environment, e.correlation_id, e.status,
            e.occurred_at, e.received_at, e.duplicate_count
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;
    private final ObjectMapper objectMapper;

    public EventQueryService(NamedParameterJdbcTemplate jdbc, ProjectRepository projectRepository,
                             OrganizationAccess access, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.projectRepository = projectRepository;
        this.access = access;
        this.objectMapper = objectMapper;
    }

    public Page<EventSummary> list(UUID organizationId, UUID userId, UUID projectId, EventFilter filter) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);

        int limit = filter.limit() == null ? DEFAULT_LIMIT : Math.clamp(filter.limit(), 1, MAX_LIMIT);

        StringBuilder sql = new StringBuilder("SELECT ").append(SUMMARY_COLUMNS).append("""
                FROM events e
                JOIN environments env ON env.id = e.environment_id
                WHERE e.organization_id = :organizationId AND e.project_id = :projectId
                """);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("organizationId", organizationId)
                .addValue("projectId", projectId)
                .addValue("limit", limit + 1);

        addFilter(sql, params, "env.slug", "environment", filter.environment());
        addFilter(sql, params, "e.name", "name", filter.name());
        addFilter(sql, params, "e.source", "source", filter.source());
        addFilter(sql, params, "e.correlation_id", "correlationId", filter.correlationId());

        if (filter.status() != null && !filter.status().isBlank()) {
            EventStatus status = EventStatus.parse(filter.status())
                    .orElseThrow(() -> new BadRequestException("status: use 'success' ou 'failure'."));
            sql.append(" AND e.status = :status");
            params.addValue("status", status.name());
        }
        if (filter.from() != null) {
            sql.append(" AND e.received_at >= :from");
            params.addValue("from", Timestamp.from(filter.from()));
        }
        if (filter.to() != null) {
            sql.append(" AND e.received_at < :to");
            params.addValue("to", Timestamp.from(filter.to()));
        }
        if (filter.cursor() != null && !filter.cursor().isBlank()) {
            EventCursor cursor = EventCursor.decode(filter.cursor())
                    .orElseThrow(() -> new BadRequestException("cursor inválido."));
            // "Eventos que vêm DEPOIS do cursor na ordem decrescente."
            sql.append(" AND (e.received_at, e.id) < (:cursorAt, :cursorId)");
            params.addValue("cursorAt", Timestamp.from(cursor.receivedAt()));
            params.addValue("cursorId", cursor.id());
        }

        // Pedimos UM a mais do que o limite: se ele vier, existe próxima página.
        sql.append(" ORDER BY e.received_at DESC, e.id DESC LIMIT :limit");
        List<EventSummary> rows = jdbc.query(sql.toString(), params, (rs, i) -> mapSummary(rs));

        if (rows.size() <= limit) {
            return new Page<>(rows, null);
        }
        List<EventSummary> page = rows.subList(0, limit);
        EventSummary last = page.getLast();
        return new Page<>(List.copyOf(page), new EventCursor(last.receivedAt(), last.id()).encode());
    }

    public EventDetail get(UUID organizationId, UUID userId, UUID projectId, UUID eventId) {
        access.require(organizationId, userId, Role.DEVELOPER);
        requireProject(organizationId, projectId);

        String sql = "SELECT " + SUMMARY_COLUMNS + """
                , e.error_message, e.payload::text AS payload, e.metadata::text AS metadata, e.last_duplicate_at
                FROM events e
                JOIN environments env ON env.id = e.environment_id
                WHERE e.id = :eventId AND e.organization_id = :organizationId AND e.project_id = :projectId
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("eventId", eventId)
                .addValue("organizationId", organizationId)
                .addValue("projectId", projectId);

        return jdbc.query(sql, params, (rs, i) -> new EventDetail(
                        mapSummary(rs),
                        rs.getString("error_message"),
                        parseJson(rs.getString("payload")),
                        parseJson(rs.getString("metadata")),
                        instant(rs, "last_duplicate_at")))
                .stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Evento não encontrado."));
    }

    public List<RejectedEventView> listRejected(UUID organizationId, UUID userId, UUID projectId) {
        access.require(organizationId, userId, Role.DEVELOPER);
        requireProject(organizationId, projectId);

        String sql = """
                SELECT id, received_at, reason, errors::text AS errors, raw_body
                FROM rejected_events
                WHERE organization_id = :organizationId AND project_id = :projectId
                ORDER BY received_at DESC
                LIMIT 100
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("organizationId", organizationId)
                .addValue("projectId", projectId);

        return jdbc.query(sql, params, (rs, i) -> new RejectedEventView(
                rs.getObject("id", UUID.class),
                instant(rs, "received_at"),
                rs.getString("reason"),
                objectMapper.readValue(rs.getString("errors"), new TypeReference<List<String>>() { }),
                rs.getString("raw_body")));
    }

    private static void addFilter(StringBuilder sql, MapSqlParameterSource params, String column, String param,
                                  String value) {
        if (value != null && !value.isBlank()) {
            sql.append(" AND ").append(column).append(" = :").append(param);
            params.addValue(param, value.trim());
        }
    }

    private static EventSummary mapSummary(ResultSet rs) throws SQLException {
        return new EventSummary(
                rs.getObject("id", UUID.class),
                rs.getString("external_id"),
                rs.getString("name"),
                rs.getString("source"),
                rs.getString("environment"),
                rs.getString("correlation_id"),
                rs.getString("status"),
                instant(rs, "occurred_at"),
                instant(rs, "received_at"),
                rs.getInt("duplicate_count"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private Object parseJson(String json) {
        return json == null ? null : objectMapper.readValue(json, Object.class);
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }
}
