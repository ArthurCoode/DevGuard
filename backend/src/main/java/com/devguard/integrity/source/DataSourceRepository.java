package com.devguard.integrity.source;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Acesso à tabela data_sources com JDBC (sem JPA). Motivos:
 *  - o id é gerado ANTES do INSERT, porque entra na criptografia da senha
 *    (é o "dado associado" do SecretCipher);
 *  - "columns" é JSONB, que é simples de gravar com "?::jsonb".
 * Toda consulta filtra por organization_id E project_id (isolamento: um id
 * de outra empresa simplesmente "não existe" aqui).
 */
@Repository
public class DataSourceRepository {

    public enum SourceType { POSTGRESQL, CSV }

    public enum SourceStatus { UNTESTED, CONNECTED, FAILED, READY }

    /** Uma linha de data_sources + nomes do ambiente e do responsável (para a tela). */
    public record SourceRow(UUID id, UUID organizationId, UUID projectId, UUID environmentId, String environmentSlug,
                            String name, SourceType type, SourceStatus status, UUID ownerUserId, String ownerName,
                            String host, Integer port, String databaseName, String username, String sslMode,
                            String passwordCiphertext, Instant passwordUpdatedAt, String fileName,
                            List<String> columns, Integer rowCount, Instant lastTestedAt, String lastTestError,
                            Instant lastUsedAt, Instant createdAt, Instant updatedAt) {
        @Override
        public String toString() {
            return "SourceRow[" + id + ", " + name + ", " + type + "]"; // nunca o ciphertext em log
        }
    }

    private static final String SELECT = """
            SELECT s.*, e.slug AS environment_slug, u.name AS owner_name
            FROM data_sources s
            JOIN environments e ON e.id = s.environment_id
            LEFT JOIN users u ON u.id = s.owner_user_id
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public DataSourceRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public List<SourceRow> findAll(UUID organizationId, UUID projectId) {
        return jdbc.query(SELECT + " WHERE s.organization_id = ? AND s.project_id = ? ORDER BY s.name",
                mapper(), organizationId, projectId);
    }

    public Optional<SourceRow> find(UUID organizationId, UUID projectId, UUID id) {
        return jdbc.query(SELECT + " WHERE s.organization_id = ? AND s.project_id = ? AND s.id = ?",
                mapper(), organizationId, projectId, id).stream().findFirst();
    }

    public void insertPostgres(UUID id, UUID organizationId, UUID projectId, UUID environmentId, String name,
                               UUID ownerUserId, String host, int port, String database, String username,
                               String sslMode, String passwordCiphertext, UUID createdBy) {
        jdbc.update("""
                INSERT INTO data_sources (id, organization_id, project_id, environment_id, name, type, status,
                    owner_user_id, host, port, database_name, username, ssl_mode, password_ciphertext,
                    password_updated_at, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, 'POSTGRESQL', 'UNTESTED', ?, ?, ?, ?, ?, ?, ?, now(), ?)
                """, id, organizationId, projectId, environmentId, name, ownerUserId, host, port, database,
                username, sslMode, passwordCiphertext, createdBy);
    }

    public void insertCsv(UUID id, UUID organizationId, UUID projectId, UUID environmentId, String name,
                          UUID ownerUserId, String fileName, List<String> columns, int rowCount, UUID createdBy) {
        jdbc.update("""
                INSERT INTO data_sources (id, organization_id, project_id, environment_id, name, type, status,
                    owner_user_id, file_name, columns, row_count, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, 'CSV', 'READY', ?, ?, ?::jsonb, ?, ?)
                """, id, organizationId, projectId, environmentId, name, ownerUserId, fileName,
                objectMapper.writeValueAsString(columns), rowCount, createdBy);
    }

    /**
     * batchUpdate: manda as linhas em LOTES para o banco, numa ida só por lote,
     * em vez de um INSERT por linha. Com 50 mil linhas, a diferença é de
     * segundos para minutos.
     */
    public void insertCsvRows(UUID sourceId, List<Map<String, String>> rows) {
        final int batchSize = 1000;
        for (int start = 0; start < rows.size(); start += batchSize) {
            List<Object[]> batch = new ArrayList<>();
            int end = Math.min(start + batchSize, rows.size());
            for (int i = start; i < end; i++) {
                batch.add(new Object[]{sourceId, i + 1, objectMapper.writeValueAsString(rows.get(i))});
            }
            jdbc.batchUpdate("INSERT INTO csv_rows (source_id, row_number, data) VALUES (?, ?, ?::jsonb)", batch);
        }
    }

    public List<Map<String, String>> csvRows(UUID sourceId, int limit) {
        TypeReference<LinkedHashMap<String, String>> type = new TypeReference<>() {
        };
        return jdbc.query("SELECT data::text FROM csv_rows WHERE source_id = ? ORDER BY row_number LIMIT ?",
                (rs, i) -> objectMapper.readValue(rs.getString(1), type), sourceId, limit);
    }

    public void update(SourceRow row) {
        jdbc.update("""
                UPDATE data_sources
                SET name = ?, environment_id = ?, owner_user_id = ?, host = ?, port = ?, database_name = ?,
                    username = ?, ssl_mode = ?, status = ?, updated_at = now()
                WHERE id = ? AND organization_id = ?
                """, row.name(), row.environmentId(), row.ownerUserId(), row.host(), row.port(), row.databaseName(),
                row.username(), row.sslMode(), row.status().name(), row.id(), row.organizationId());
    }

    public void updatePassword(UUID id, UUID organizationId, String passwordCiphertext) {
        jdbc.update("""
                UPDATE data_sources SET password_ciphertext = ?, password_updated_at = now(), updated_at = now()
                WHERE id = ? AND organization_id = ?
                """, passwordCiphertext, id, organizationId);
    }

    public void recordTest(UUID id, UUID organizationId, SourceStatus status, String error) {
        jdbc.update("""
                UPDATE data_sources
                SET status = ?, last_test_error = ?, last_tested_at = now(),
                    last_used_at = CASE WHEN ? THEN now() ELSE last_used_at END
                WHERE id = ? AND organization_id = ?
                """, status.name(), error, status == SourceStatus.CONNECTED, id, organizationId);
    }

    public void delete(UUID id, UUID organizationId) {
        jdbc.update("DELETE FROM data_sources WHERE id = ? AND organization_id = ?", id, organizationId);
    }

    private RowMapper<SourceRow> mapper() {
        return (rs, i) -> new SourceRow(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getObject("project_id", UUID.class),
                rs.getObject("environment_id", UUID.class),
                rs.getString("environment_slug"),
                rs.getString("name"),
                SourceType.valueOf(rs.getString("type")),
                SourceStatus.valueOf(rs.getString("status")),
                rs.getObject("owner_user_id", UUID.class),
                rs.getString("owner_name"),
                rs.getString("host"),
                (Integer) rs.getObject("port"),
                rs.getString("database_name"),
                rs.getString("username"),
                rs.getString("ssl_mode"),
                rs.getString("password_ciphertext"),
                instant(rs, "password_updated_at"),
                rs.getString("file_name"),
                columns(rs.getString("columns")),
                (Integer) rs.getObject("row_count"),
                instant(rs, "last_tested_at"),
                rs.getString("last_test_error"),
                instant(rs, "last_used_at"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    private List<String> columns(String json) {
        return json == null ? null : objectMapper.readValue(json, new TypeReference<List<String>>() {
        });
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
