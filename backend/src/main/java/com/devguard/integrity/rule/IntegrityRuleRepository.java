package com.devguard.integrity.rule;

import com.devguard.integrity.source.DataSourceRepository.SourceType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Regras de integridade com JDBC (config é JSONB, mesmo motivo das fontes de dados). */
@Repository
public class IntegrityRuleRepository {

    public record RuleRow(UUID id, UUID organizationId, UUID projectId, String name, String description,
                          UUID leftSourceId, String leftSourceName, SourceType leftSourceType, String leftTable,
                          UUID rightSourceId, String rightSourceName, SourceType rightSourceType, String rightTable,
                          RuleSpec spec, int frequencyMinutes, boolean enabled, Instant nextRunAt, Instant lastRunAt,
                          Instant createdAt, Instant updatedAt) {
    }

    /** Dados para gravar (insert e update). */
    public record RuleData(String name, String description, UUID leftSourceId, String leftTable,
                           UUID rightSourceId, String rightTable, RuleSpec spec, int frequencyMinutes,
                           boolean enabled) {
    }

    private static final String SELECT = """
            SELECT r.*, ls.name AS left_source_name, ls.type AS left_source_type,
                   rs.name AS right_source_name, rs.type AS right_source_type
            FROM integrity_rules r
            JOIN data_sources ls ON ls.id = r.left_source_id
            JOIN data_sources rs ON rs.id = r.right_source_id
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public IntegrityRuleRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public List<RuleRow> findAll(UUID organizationId, UUID projectId) {
        return jdbc.query(SELECT + " WHERE r.organization_id = ? AND r.project_id = ? ORDER BY r.name",
                mapper(), organizationId, projectId);
    }

    public Optional<RuleRow> find(UUID organizationId, UUID projectId, UUID id) {
        return jdbc.query(SELECT + " WHERE r.organization_id = ? AND r.project_id = ? AND r.id = ?",
                mapper(), organizationId, projectId, id).stream().findFirst();
    }

    /** Sem filtro de organização: uso interno do motor de verificação (o job não tem "usuário logado"). */
    public Optional<RuleRow> findById(UUID id) {
        return jdbc.query(SELECT + " WHERE r.id = ?", mapper(), id).stream().findFirst();
    }

    /** RETURNING id: o banco gera o UUID e devolve na mesma ida. */
    public UUID insert(UUID organizationId, UUID projectId, RuleData data, UUID createdBy) {
        return jdbc.queryForObject("""
                INSERT INTO integrity_rules (organization_id, project_id, name, description, left_source_id, left_table,
                    right_source_id, right_table, config, frequency_minutes, enabled, next_run_at, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, CASE WHEN ? THEN now() END, ?)
                RETURNING id
                """, UUID.class, organizationId, projectId, data.name(), data.description(), data.leftSourceId(),
                data.leftTable(), data.rightSourceId(), data.rightTable(), objectMapper.writeValueAsString(data.spec()),
                data.frequencyMinutes(), data.enabled(), data.enabled(), createdBy);
    }

    /**
     * next_run_at:
     *  - desativou -> NULL (o job ignora);
     *  - reativou  -> agora (roda logo, em vez de esperar o horário antigo);
     *  - continuou ativa -> mantém.
     */
    public void update(UUID organizationId, UUID id, RuleData data) {
        jdbc.update("""
                UPDATE integrity_rules
                SET name = ?, description = ?, left_source_id = ?, left_table = ?, right_source_id = ?, right_table = ?,
                    config = ?::jsonb, frequency_minutes = ?,
                    next_run_at = CASE WHEN NOT ? THEN NULL
                                       WHEN NOT enabled THEN now()
                                       ELSE next_run_at END,
                    enabled = ?, updated_at = now()
                WHERE id = ? AND organization_id = ?
                """, data.name(), data.description(), data.leftSourceId(), data.leftTable(), data.rightSourceId(),
                data.rightTable(), objectMapper.writeValueAsString(data.spec()), data.frequencyMinutes(),
                data.enabled(), data.enabled(), id, organizationId);
    }

    public void delete(UUID organizationId, UUID id) {
        jdbc.update("DELETE FROM integrity_rules WHERE id = ? AND organization_id = ?", id, organizationId);
    }

    private RowMapper<RuleRow> mapper() {
        return (rs, i) -> new RuleRow(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getObject("project_id", UUID.class),
                rs.getString("name"),
                rs.getString("description"),
                rs.getObject("left_source_id", UUID.class),
                rs.getString("left_source_name"),
                SourceType.valueOf(rs.getString("left_source_type")),
                rs.getString("left_table"),
                rs.getObject("right_source_id", UUID.class),
                rs.getString("right_source_name"),
                SourceType.valueOf(rs.getString("right_source_type")),
                rs.getString("right_table"),
                objectMapper.readValue(rs.getString("config"), RuleSpec.class),
                rs.getInt("frequency_minutes"),
                rs.getBoolean("enabled"),
                instant(rs, "next_run_at"),
                instant(rs, "last_run_at"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
