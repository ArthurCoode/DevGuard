package com.devguard.auth;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** As regras da sessão moram na entidade, então dá para testá-las sem banco. */
class SessionTest {

    private static final Instant T0 = Instant.parse("2026-01-01T12:00:00Z");

    private Session newSession() {
        return new Session(UUID.randomUUID(), "hash-1", "Firefox", "127.0.0.1", T0, Duration.ofDays(30));
    }

    @Test
    void sessaoNovaEstaAtivaAteExpirar() {
        Session session = newSession();
        assertTrue(session.isActive(T0.plus(Duration.ofDays(29))));
        assertFalse(session.isActive(T0.plus(Duration.ofDays(30))));
    }

    @Test
    void sessaoRevogadaNaoEstaAtiva() {
        Session session = newSession();
        session.revoke("logout", T0.plusSeconds(60));
        assertFalse(session.isActive(T0.plusSeconds(61)));
        assertEquals("logout", session.getRevokedReason());
    }

    @Test
    void revogarDuasVezesMantemOPrimeiroMotivo() {
        Session session = newSession();
        session.revoke("logout", T0.plusSeconds(60));
        session.revoke("refresh_token_reuse", T0.plusSeconds(120));
        assertEquals("logout", session.getRevokedReason());
        assertEquals(T0.plusSeconds(60), session.getRevokedAt());
    }

    @Test
    void rotacaoAtualizaUltimoUsoEJanelaDeTolerancia() {
        Session session = newSession();
        assertFalse(session.rotatedWithin(Duration.ofSeconds(10), T0), "sem rotação ainda");

        Instant rotatedAt = T0.plus(Duration.ofHours(1));
        session.rotate("hash-2", "10.0.0.1", rotatedAt);

        assertEquals(rotatedAt, session.getLastUsedAt());
        assertEquals("10.0.0.1", session.getIpAddress());
        assertTrue(session.rotatedWithin(Duration.ofSeconds(10), rotatedAt.plusSeconds(5)));
        assertFalse(session.rotatedWithin(Duration.ofSeconds(10), rotatedAt.plusSeconds(11)));
    }

    @Test
    void userAgentMuitoLongoEhCortadoEm255() {
        Session session = new Session(UUID.randomUUID(), "h", "x".repeat(400), null, T0, Duration.ofDays(1));
        assertEquals(255, session.getUserAgent().length());
    }
}
