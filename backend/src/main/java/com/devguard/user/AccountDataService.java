package com.devguard.user;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.UnauthorizedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Direitos do titular (LGPD, art. 18): acesso/portabilidade (exportar) e eliminação (excluir a conta).
 *
 * O que some e o que fica ao excluir:
 * - some: usuário, sessões, tokens, vínculos com organizações e os registros de login (sem organização);
 * - organização em que ele era o único membro: some inteira, com tudo dentro;
 * - fica, anonimizado: o histórico das organizações onde há outras pessoas (autor e IP apagados).
 *   O time continua sabendo O QUE aconteceu, sem saber mais QUEM nem de onde.
 */
@Service
public class AccountDataService {

    public static final String CONFIRMATION = "EXCLUIR";

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;

    public AccountDataService(JdbcTemplate jdbc, UserRepository users, PasswordEncoder passwordEncoder,
                              AuditService audit) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> export(UUID userId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("exportedAt", Instant.now().toString());
        data.put("about", "Dados pessoais da sua conta na DevGuard (LGPD, art. 18, II e V). "
                + "Dados das organizações (projetos, eventos, incidentes) pertencem a cada organização.");
        data.put("user", jdbc.queryForMap("""
                SELECT id, name, email, email_verified_at AS "emailVerifiedAt", created_at AS "createdAt"
                FROM users WHERE id = ?
                """, userId));
        data.put("organizations", jdbc.queryForList("""
                SELECT o.name, o.slug, m.role, m.created_at AS "joinedAt"
                FROM memberships m JOIN organizations o ON o.id = m.organization_id
                WHERE m.user_id = ? ORDER BY m.created_at
                """, userId));
        data.put("sessions", jdbc.queryForList("""
                SELECT created_at AS "createdAt", last_used_at AS "lastUsedAt", expires_at AS "expiresAt",
                       revoked_at AS "revokedAt", ip_address AS "ipAddress", user_agent AS "userAgent"
                FROM sessions WHERE user_id = ? ORDER BY created_at DESC
                """, userId));
        data.put("activity", jdbc.queryForList("""
                SELECT a.created_at AS "at", o.name AS "organization", a.action, a.target_type AS "targetType",
                       a.ip_address AS "ipAddress"
                FROM audit_logs a LEFT JOIN organizations o ON o.id = a.organization_id
                WHERE a.actor_user_id = ? ORDER BY a.created_at DESC LIMIT 5000
                """, userId));
        return data;
    }

    @Transactional
    public void delete(UUID userId, String password, String confirmation, String ipAddress) {
        User user = users.findById(userId).orElseThrow(() -> new UnauthorizedException("Sessão inválida."));
        if (!CONFIRMATION.equals(confirmation)) {
            throw new BadRequestException("Digite " + CONFIRMATION + " para confirmar.");
        }
        if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            // 400 e não 401: o front trataria 401 como "sessão expirada" e deslogaria.
            throw new BadRequestException("Senha incorreta.");
        }

        List<Map<String, Object>> memberships = jdbc.queryForList("""
                SELECT m.organization_id AS id, o.name, m.role,
                       (SELECT count(*) FROM memberships x WHERE x.organization_id = m.organization_id) AS members,
                       (SELECT count(*) FROM memberships x WHERE x.organization_id = m.organization_id
                          AND x.role = 'OWNER') AS owners
                FROM memberships m JOIN organizations o ON o.id = m.organization_id
                WHERE m.user_id = ?
                FOR UPDATE OF m
                """, userId);

        // Única pessoa dona de uma organização com outros membros: o time ficaria sem dono.
        List<String> blocking = memberships.stream()
                .filter(m -> "OWNER".equals(m.get("role")) && ((Number) m.get("members")).intValue() > 1
                        && ((Number) m.get("owners")).intValue() == 1)
                .map(m -> (String) m.get("name"))
                .toList();
        if (!blocking.isEmpty()) {
            throw new ConflictException("Antes de excluir a conta, passe a posse (papel OWNER) para outra pessoa em: "
                    + String.join(", ", blocking) + ".");
        }

        for (Map<String, Object> m : memberships) {
            UUID organizationId = (UUID) m.get("id");
            if (((Number) m.get("members")).intValue() == 1) {
                jdbc.update("DELETE FROM organizations WHERE id = ?", organizationId);
            } else {
                // Sem nome nem e-mail: o próprio registro da exclusão não pode guardar o dado que está sendo apagado.
                audit.record(new AuditEntry(organizationId, null, "user.account_deleted", "user", userId, Map.of(),
                        null));
            }
        }

        jdbc.update("DELETE FROM audit_logs WHERE actor_user_id = ? AND organization_id IS NULL", userId);
        jdbc.update("UPDATE audit_logs SET ip_address = NULL WHERE actor_user_id = ?", userId);
        // memberships, sessions e account_tokens: ON DELETE CASCADE. Autoria no resto: ON DELETE SET NULL.
        jdbc.update("DELETE FROM users WHERE id = ?", userId);
    }
}
