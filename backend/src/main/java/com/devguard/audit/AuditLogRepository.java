package com.devguard.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * LEITURA do histórico de auditoria. A gravação continua no AuditService
 * (append-only); aqui só tem SELECT.
 *
 * Os LEFT JOINs dão nome às coisas: quem fez (users), quem sofreu a ação
 * quando o alvo é uma pessoa (users de novo, com outro apelido), o número
 * do incidente, a chave do registro divergente e o projeto. São todos por
 * chave primária, então custam pouco. LEFT e não INNER: se o alvo foi
 * apagado, a linha do histórico CONTINUA aparecendo — só sem o nome atual
 * (aí vale o nome guardado no metadata, quando existe).
 */
@Repository
public class AuditLogRepository {

    private static final String SELECT = """
            SELECT a.id, a.created_at, a.action, a.target_type, a.target_id, a.metadata::text AS metadata,
                   a.ip_address,
                   u.id AS actor_id, u.name AS actor_name, u.email AS actor_email,
                   CASE a.target_type
                       WHEN 'user' THEN tu.name
                       WHEN 'incident' THEN 'INC-' || inc.number
                       WHEN 'divergence' THEN dv.record_key
                       ELSE a.metadata ->> 'name'
                   END AS target_label,
                   pr.id AS project_id, pr.name AS project_name
            FROM audit_logs a
            LEFT JOIN users u ON u.id = a.actor_user_id
            LEFT JOIN users tu ON a.target_type = 'user' AND tu.id = a.target_id
            LEFT JOIN incidents inc ON a.target_type = 'incident' AND inc.id = a.target_id
            LEFT JOIN divergences dv ON a.target_type = 'divergence' AND dv.id = a.target_id
            LEFT JOIN projects pr ON pr.organization_id = a.organization_id AND pr.id = COALESCE(
                    inc.project_id,
                    dv.project_id,
                    CASE WHEN a.target_type = 'project' THEN a.target_id END,
                    -- só converte se PARECE um UUID: um texto torto no metadata não pode derrubar a consulta
                    CASE WHEN a.metadata ->> 'projectId' ~ '^[0-9a-fA-F-]{36}$'
                         THEN (a.metadata ->> 'projectId')::uuid END)
            WHERE a.organization_id = ?
            """;

    private final JdbcTemplate jdbc;

    public AuditLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Filter(List<String> categories, UUID actorId, Instant cursorCreatedAt, UUID cursorId) {
    }

    public record Row(UUID id, Instant createdAt, String action, String targetType, UUID targetId, String metadata,
                      String ipAddress, UUID actorId, String actorName, String actorEmail, String targetLabel,
                      UUID projectId, String projectName) {
    }

    public List<Row> list(UUID organizationId, Filter filter, int limitPlusOne) {
        StringBuilder sql = new StringBuilder(SELECT);
        List<Object> args = new ArrayList<>(List.of(organizationId));
        if (filter.categories() != null && !filter.categories().isEmpty()) {
            // "project.created" -> categoria "project". split_part é o "split" do PostgreSQL.
            sql.append(" AND split_part(a.action, '.', 1) = ANY (?)");
            args.add(filter.categories().toArray(String[]::new));
        }
        if (filter.actorId() != null) {
            sql.append(" AND a.actor_user_id = ?");
            args.add(filter.actorId());
        }
        if (filter.cursorCreatedAt() != null) {
            // Comparação de TUPLA: "vem depois de (data, id)" na ordem decrescente.
            sql.append(" AND (a.created_at, a.id) < (?, ?)");
            args.add(Timestamp.from(filter.cursorCreatedAt()));
            args.add(filter.cursorId());
        }
        // Usa o índice ix_audit_logs_org_created (organization_id, created_at DESC).
        sql.append(" ORDER BY a.created_at DESC, a.id DESC LIMIT ?");
        args.add(limitPlusOne);
        return jdbc.query(sql.toString(), (rs, i) -> row(rs), args.toArray());
    }

    private static Row row(ResultSet rs) throws SQLException {
        return new Row(
                rs.getObject("id", UUID.class),
                rs.getTimestamp("created_at").toInstant(),
                rs.getString("action"),
                rs.getString("target_type"),
                rs.getObject("target_id", UUID.class),
                rs.getString("metadata"),
                rs.getString("ip_address"),
                rs.getObject("actor_id", UUID.class),
                rs.getString("actor_name"),
                rs.getString("actor_email"),
                rs.getString("target_label"),
                rs.getObject("project_id", UUID.class),
                rs.getString("project_name"));
    }
}
