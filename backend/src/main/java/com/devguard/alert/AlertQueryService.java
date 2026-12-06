package com.devguard.alert;

import com.devguard.alert.AlertDtos.AlertView;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Lista os alertas de um projeto (mais recentes primeiro). Qualquer membro pode ver. */
@Service
public class AlertQueryService {

    static final int LIMIT = 100;

    private static final String BASE_SQL = """
            SELECT a.id, a.rule_id, r.name AS rule_name, a.type, a.status, a.title, a.details::text AS details,
                   a.opened_at, a.last_seen_at, a.resolved_at, a.occurrence_count
            FROM alerts a
            JOIN alert_rules r ON r.id = a.rule_id
            WHERE a.organization_id = ? AND a.project_id = ?
            """;

    private final JdbcTemplate jdbc;
    private final OrganizationAccess access;
    private final ProjectRepository projectRepository;
    private final ObjectMapper objectMapper;

    public AlertQueryService(JdbcTemplate jdbc, OrganizationAccess access, ProjectRepository projectRepository,
                             ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.access = access;
        this.projectRepository = projectRepository;
        this.objectMapper = objectMapper;
    }

    /** @param status "open", "resolved" ou null (todos) */
    @Transactional(readOnly = true)
    public List<AlertView> list(UUID organizationId, UUID userId, UUID projectId, String status) {
        access.require(organizationId, userId, Role.VIEWER);
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));

        StringBuilder sql = new StringBuilder(BASE_SQL);
        List<Object> args = new ArrayList<>(List.of(organizationId, projectId));
        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toUpperCase(Locale.ROOT);
            if (!normalized.equals("OPEN") && !normalized.equals("RESOLVED")) {
                throw new BadRequestException("status deve ser 'open' ou 'resolved'.");
            }
            sql.append(" AND a.status = ?");
            args.add(normalized);
        }
        // Abertos primeiro (o que precisa de atenção), depois os mais recentes.
        sql.append(" ORDER BY (a.status = 'OPEN') DESC, a.opened_at DESC LIMIT ").append(LIMIT);

        return jdbc.query(sql.toString(), (rs, i) -> new AlertView(
                rs.getObject("id", UUID.class),
                rs.getObject("rule_id", UUID.class),
                rs.getString("rule_name"),
                rs.getString("type"),
                rs.getString("status"),
                rs.getString("title"),
                objectMapper.readTree(rs.getString("details")),
                rs.getObject("opened_at", OffsetDateTime.class).toInstant(),
                rs.getObject("last_seen_at", OffsetDateTime.class).toInstant(),
                rs.getObject("resolved_at", OffsetDateTime.class) == null ? null
                        : rs.getObject("resolved_at", OffsetDateTime.class).toInstant(),
                rs.getInt("occurrence_count")), args.toArray());
    }
}
