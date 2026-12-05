package com.devguard.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Gerenciamento das sessões ativas do próprio usuário (spec 3.2). */
@RestController
@RequestMapping("/api/me/sessions")
public class SessionController {

    private final SessionService sessionService;

    public SessionController(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    @GetMapping
    public List<SessionView> list(@AuthenticationPrincipal Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        String currentSessionId = jwt.getClaimAsString("sid");
        return sessionService.listActive(userId).stream()
                .map(session -> SessionView.from(session, session.getId().toString().equals(currentSessionId)))
                .toList();
    }

    /** "Sair deste dispositivo": encerra uma sessão específica. */
    @DeleteMapping("/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId, HttpServletRequest http) {
        sessionService.revoke(sessionId, UUID.fromString(jwt.getSubject()), "revoked_by_user", http.getRemoteAddr());
    }

    /** "current" diz ao frontend qual linha é o dispositivo que está fazendo a consulta. */
    public record SessionView(UUID id, String userAgent, String ipAddress, Instant createdAt,
                              Instant lastUsedAt, Instant expiresAt, boolean current) {
        static SessionView from(Session session, boolean current) {
            return new SessionView(session.getId(), session.getUserAgent(), session.getIpAddress(),
                    session.getCreatedAt(), session.getLastUsedAt(), session.getExpiresAt(), current);
        }
    }
}
