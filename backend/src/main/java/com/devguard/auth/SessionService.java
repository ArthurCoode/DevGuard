package com.devguard.auth;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.auth.AuthExceptions.InvalidRefreshTokenException;
import com.devguard.auth.AuthExceptions.SessionNotFoundException;
import com.devguard.config.SessionProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class SessionService {

    /**
     * Se o token ANTERIOR aparecer até 10s depois de uma rotação, tratamos como
     * requisição duplicada do próprio cliente (ex.: duas abas pedindo refresh
     * ao mesmo tempo) e só recusamos, sem derrubar a sessão. Depois disso,
     * reuso de token antigo é tratado como possível roubo.
     */
    static final Duration CONCURRENT_REFRESH_GRACE = Duration.ofSeconds(10);

    private final SessionRepository sessionRepository;
    private final SessionProperties properties;
    private final AuditService auditService;

    public SessionService(SessionRepository sessionRepository, SessionProperties properties, AuditService auditService) {
        this.sessionRepository = sessionRepository;
        this.properties = properties;
        this.auditService = auditService;
    }

    public record IssuedSession(Session session, String refreshToken) {
    }

    @Transactional
    public IssuedSession create(UUID userId, String userAgent, String ipAddress) {
        String refreshToken = RefreshTokens.generate();
        Session session = sessionRepository.save(new Session(
                userId, RefreshTokens.hash(refreshToken), userAgent, ipAddress,
                Instant.now(), properties.refreshTokenTtl()));
        return new IssuedSession(session, refreshToken);
    }

    /**
     * Cada refresh token vale uma vez. Um token já trocado apresentado de novo indica roubo:
     * não dá para saber quem é o dono legítimo, então a sessão inteira cai.
     */
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public IssuedSession rotate(String refreshToken, String ipAddress) {
        Instant now = Instant.now();
        String hash = RefreshTokens.hash(refreshToken);

        Optional<Session> current = sessionRepository.findByRefreshTokenHash(hash);
        if (current.isPresent()) {
            Session session = current.get();
            if (!session.isActive(now)) {
                throw new InvalidRefreshTokenException();
            }
            String newRefreshToken = RefreshTokens.generate();
            session.rotate(RefreshTokens.hash(newRefreshToken), ipAddress, now);
            return new IssuedSession(session, newRefreshToken);
        }

        sessionRepository.findByPreviousRefreshTokenHash(hash)
                .ifPresent(session -> handleReuse(session, ipAddress, now));
        throw new InvalidRefreshTokenException();
    }

    private void handleReuse(Session session, String ipAddress, Instant now) {
        if (!session.isActive(now) || session.rotatedWithin(CONCURRENT_REFRESH_GRACE, now)) {
            return;
        }
        session.revoke("refresh_token_reuse", now);
        auditService.record(new AuditEntry(
                null, session.getUserId(), "auth.session.reuse_detected",
                "session", session.getId(), Map.of(), ipAddress));
    }

    /** Busca por (id, userId): sessão de outra pessoa responde igual a inexistente. */
    @Transactional
    public void revoke(UUID sessionId, UUID userId, String reason, String ipAddress) {
        Session session = sessionRepository.findByIdAndUserId(sessionId, userId)
                .orElseThrow(SessionNotFoundException::new);
        session.revoke(reason, Instant.now());
        auditService.record(new AuditEntry(
                null, userId, "auth.session.revoked", "session", sessionId,
                Map.of("reason", reason), ipAddress));
    }

    /** Usado na redefinição de senha: quem entrou com a senha antiga perde o acesso na hora. */
    @Transactional
    public int revokeAll(UUID userId, String reason, String ipAddress) {
        int revoked = sessionRepository.revokeAllActive(userId, reason, Instant.now());
        auditService.record(new AuditEntry(
                null, userId, "auth.session.revoked_all", "user", userId,
                Map.of("reason", reason, "sessions", revoked), ipAddress));
        return revoked;
    }

    @Transactional(readOnly = true)
    public List<Session> listActive(UUID userId) {
        return sessionRepository
                .findAllByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(userId, Instant.now());
    }
}
