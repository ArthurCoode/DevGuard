package com.devguard.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

/**
 * Grava registros de auditoria (spec 14.4).
 *
 * Por que JdbcTemplate e não uma entidade JPA? A auditoria é "append-only":
 * só inserimos, nunca lemos para editar. Uma entidade traria rastreamento de
 * mudanças, cache e dirty checking que não servem para nada aqui. Um INSERT
 * direto é mais simples, mais rápido e deixa explícito que não existe update.
 */
@Service
public class AuditService {

    private static final String INSERT_SQL = """
            INSERT INTO audit_logs
                (organization_id, actor_user_id, action, target_type, target_id, metadata, ip_address)
            VALUES (?, ?, ?, ?, ?, ?::jsonb, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public AuditService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void record(AuditEntry entry) {
        jdbcTemplate.update(INSERT_SQL,
                entry.organizationId(),
                entry.actorUserId(),
                entry.action(),
                entry.targetType(),
                entry.targetId(),
                objectMapper.writeValueAsString(entry.metadata()),
                entry.ipAddress());
    }

    /**
     * Um "record" do Java é uma classe imutável só de dados: o compilador gera
     * construtor, getters (organizationId(), action()...), equals e toString.
     */
    public record AuditEntry(
            UUID organizationId,
            UUID actorUserId,
            String action,
            String targetType,
            UUID targetId,
            Map<String, Object> metadata,
            String ipAddress
    ) {
        public AuditEntry {
            metadata = metadata == null ? Map.of() : metadata;
        }
    }
}
