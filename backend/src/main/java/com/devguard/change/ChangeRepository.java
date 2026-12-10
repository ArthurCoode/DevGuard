package com.devguard.change;

import com.devguard.change.ChangeRiskEngine.Assessment;
import com.devguard.change.ChangeRiskEngine.Factor;
import com.devguard.change.ChangeRiskEngine.FileChange;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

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
public class ChangeRepository {

    private static final TypeReference<List<FileChange>> FILES = new TypeReference<>() {
    };
    private static final TypeReference<List<Factor>> FACTORS = new TypeReference<>() {
    };

    public record IntegrationRow(UUID id, UUID organizationId, UUID projectId, String repository, String secretCipher,
                                 String tokenCipher, Instant lastDeliveryAt, String lastDeliveryStatus,
                                 Instant createdAt) {
    }

    public record PullRequestRow(UUID id, UUID organizationId, UUID projectId, String repository, int number,
                                 String title, String author, String url, String baseBranch, String headBranch,
                                 String headSha, String state, boolean draft, int additions, int deletions,
                                 int changedFiles, List<FileChange> files, int riskScore, String riskLevel,
                                 List<Factor> riskFactors, Instant openedAt, Instant mergedAt, Instant closedAt,
                                 Instant analyzedAt) {
    }

    /** O que o webhook traz de um PR (sem os arquivos: esses vêm da API do GitHub, se houver token). */
    public record PullRequestData(String repository, int number, String title, String author, String url,
                                  String baseBranch, String headBranch, String headSha, String state, boolean draft,
                                  int additions, int deletions, int changedFiles, Instant openedAt, Instant mergedAt,
                                  Instant closedAt) {
    }

    public record Filter(String state, List<String> riskLevels, Instant cursorOpenedAt, UUID cursorId) {
    }

    private static final String INTEGRATION_COLUMNS = """
            id, organization_id, project_id, repository, webhook_secret_cipher, access_token_cipher,
            last_delivery_at, last_delivery_status, created_at
            """;

    private static final String PR_COLUMNS = """
            id, organization_id, project_id, repository, number, title, author, url, base_branch, head_branch,
            head_sha, state, draft, additions, deletions, changed_files, files, risk_score, risk_level,
            risk_factors, opened_at, merged_at, closed_at, analyzed_at
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public ChangeRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    // ----------------------------------------------------------------- integração

    public Optional<IntegrationRow> findIntegration(UUID projectId) {
        return jdbc.query("SELECT " + INTEGRATION_COLUMNS + " FROM github_integrations WHERE project_id = ?",
                this::integration, projectId).stream().findFirst();
    }

    public void insertIntegration(UUID organizationId, UUID projectId, String repository, String secretCipher,
                                  String tokenCipher, UUID createdBy) {
        jdbc.update("""
                INSERT INTO github_integrations (organization_id, project_id, repository, webhook_secret_cipher,
                                                 access_token_cipher, created_by)
                VALUES (?, ?, ?, ?, ?, ?)
                """, organizationId, projectId, repository, secretCipher, tokenCipher, createdBy);
    }

    public void updateIntegration(UUID projectId, String repository, String tokenCipher) {
        jdbc.update("""
                UPDATE github_integrations SET repository = ?, access_token_cipher = ?, updated_at = now()
                WHERE project_id = ?
                """, repository, tokenCipher, projectId);
    }

    public void updateSecret(UUID projectId, String secretCipher) {
        jdbc.update("UPDATE github_integrations SET webhook_secret_cipher = ?, updated_at = now() WHERE project_id = ?",
                secretCipher, projectId);
    }

    public void deleteIntegration(UUID projectId) {
        jdbc.update("DELETE FROM github_integrations WHERE project_id = ?", projectId);
    }

    public void recordDeliveryStatus(UUID projectId, String status) {
        jdbc.update("""
                UPDATE github_integrations SET last_delivery_at = now(), last_delivery_status = ?
                WHERE project_id = ?
                """, status, projectId);
    }

    /** false = esta entrega já foi processada (reenvio do GitHub). */
    public boolean registerDelivery(String deliveryId, UUID projectId, String event) {
        return jdbc.update("""
                INSERT INTO github_deliveries (delivery_id, project_id, event) VALUES (?, ?, ?)
                ON CONFLICT (delivery_id) DO NOTHING
                """, deliveryId, projectId, event) == 1;
    }

    // ----------------------------------------------------------------- pull requests

    /** Insere ou atualiza pelo número do PR e devolve o id. */
    public UUID upsertPullRequest(UUID organizationId, UUID projectId, PullRequestData pr, List<FileChange> files,
                                  Assessment risk) {
        return jdbc.queryForObject("""
                INSERT INTO pull_requests (organization_id, project_id, repository, number, title, author, url,
                    base_branch, head_branch, head_sha, state, draft, additions, deletions, changed_files, files,
                    risk_score, risk_level, risk_factors, opened_at, merged_at, closed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?::jsonb, ?, ?, ?)
                ON CONFLICT (project_id, repository, number) DO UPDATE SET
                    title = EXCLUDED.title, author = EXCLUDED.author, url = EXCLUDED.url,
                    base_branch = EXCLUDED.base_branch, head_branch = EXCLUDED.head_branch,
                    head_sha = EXCLUDED.head_sha, state = EXCLUDED.state, draft = EXCLUDED.draft,
                    additions = EXCLUDED.additions, deletions = EXCLUDED.deletions,
                    changed_files = EXCLUDED.changed_files, files = EXCLUDED.files,
                    risk_score = EXCLUDED.risk_score, risk_level = EXCLUDED.risk_level,
                    risk_factors = EXCLUDED.risk_factors, merged_at = EXCLUDED.merged_at,
                    closed_at = EXCLUDED.closed_at, analyzed_at = now(), updated_at = now()
                RETURNING id
                """, UUID.class,
                organizationId, projectId, pr.repository(), pr.number(), pr.title(), pr.author(), pr.url(),
                pr.baseBranch(), pr.headBranch(), pr.headSha(), pr.state(), pr.draft(), pr.additions(),
                pr.deletions(), pr.changedFiles(), files == null ? null : objectMapper.writeValueAsString(files),
                risk.score(), risk.level().name(), objectMapper.writeValueAsString(risk.factors()),
                ts(pr.openedAt()), ts(pr.mergedAt()), ts(pr.closedAt()));
    }

    public Optional<PullRequestRow> findPullRequest(UUID projectId, String repository, int number) {
        return jdbc.query("SELECT " + PR_COLUMNS + " FROM pull_requests WHERE project_id = ? AND repository = ? AND number = ?",
                this::pullRequest, projectId, repository, number).stream().findFirst();
    }

    public Optional<PullRequestRow> findPullRequest(UUID organizationId, UUID projectId, UUID id) {
        return jdbc.query("SELECT " + PR_COLUMNS + " FROM pull_requests WHERE organization_id = ? AND project_id = ? AND id = ?",
                this::pullRequest, organizationId, projectId, id).stream().findFirst();
    }

    /** Grava os arquivos buscados no GitHub, só se o PR ainda estiver no mesmo commit (senão a lista já é velha). */
    public boolean saveFiles(UUID id, String headSha, List<FileChange> files, Assessment risk) {
        return jdbc.update("""
                UPDATE pull_requests SET files = ?::jsonb, risk_score = ?, risk_level = ?, risk_factors = ?::jsonb,
                       analyzed_at = now(), updated_at = now()
                WHERE id = ? AND head_sha IS NOT DISTINCT FROM ?
                """, objectMapper.writeValueAsString(files), risk.score(), risk.level().name(),
                objectMapper.writeValueAsString(risk.factors()), id, headSha) == 1;
    }

    public List<PullRequestRow> list(UUID organizationId, UUID projectId, Filter filter, int limitPlusOne) {
        StringBuilder sql = new StringBuilder("SELECT " + PR_COLUMNS
                + " FROM pull_requests WHERE organization_id = ? AND project_id = ?");
        List<Object> args = new ArrayList<>(List.of(organizationId, projectId));
        if (filter.state() != null) {
            sql.append(" AND state = ?");
            args.add(filter.state());
        }
        if (filter.riskLevels() != null && !filter.riskLevels().isEmpty()) {
            sql.append(" AND risk_level = ANY (?)");
            args.add(filter.riskLevels().toArray(String[]::new));
        }
        if (filter.cursorOpenedAt() != null) {
            sql.append(" AND (opened_at, id) < (?, ?)");
            args.add(ts(filter.cursorOpenedAt()));
            args.add(filter.cursorId());
        }
        sql.append(" ORDER BY opened_at DESC, id DESC LIMIT ?");
        args.add(limitPlusOne);
        return jdbc.query(sql.toString(), this::pullRequest, args.toArray());
    }

    /** PRs integrados no intervalo, os mais recentes primeiro. */
    public List<PullRequestRow> mergedBetween(UUID projectId, Instant from, Instant to, int limit) {
        return jdbc.query("SELECT " + PR_COLUMNS + """
                 FROM pull_requests
                WHERE project_id = ? AND merged_at >= ? AND merged_at <= ?
                ORDER BY merged_at DESC
                LIMIT ?
                """, this::pullRequest, projectId, ts(from), ts(to), limit);
    }

    // ----------------------------------------------------------------- mapeamento

    private IntegrationRow integration(ResultSet rs, int i) throws SQLException {
        return new IntegrationRow(rs.getObject("id", UUID.class), rs.getObject("organization_id", UUID.class),
                rs.getObject("project_id", UUID.class), rs.getString("repository"),
                rs.getString("webhook_secret_cipher"), rs.getString("access_token_cipher"),
                instant(rs, "last_delivery_at"), rs.getString("last_delivery_status"), instant(rs, "created_at"));
    }

    private PullRequestRow pullRequest(ResultSet rs, int i) throws SQLException {
        String files = rs.getString("files");
        return new PullRequestRow(rs.getObject("id", UUID.class), rs.getObject("organization_id", UUID.class),
                rs.getObject("project_id", UUID.class), rs.getString("repository"), rs.getInt("number"),
                rs.getString("title"), rs.getString("author"), rs.getString("url"), rs.getString("base_branch"),
                rs.getString("head_branch"), rs.getString("head_sha"), rs.getString("state"), rs.getBoolean("draft"),
                rs.getInt("additions"), rs.getInt("deletions"), rs.getInt("changed_files"),
                files == null ? null : objectMapper.readValue(files, FILES), rs.getInt("risk_score"),
                rs.getString("risk_level"), objectMapper.readValue(rs.getString("risk_factors"), FACTORS),
                instant(rs, "opened_at"), instant(rs, "merged_at"), instant(rs, "closed_at"),
                instant(rs, "analyzed_at"));
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
