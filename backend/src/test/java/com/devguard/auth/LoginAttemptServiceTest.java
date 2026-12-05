package com.devguard.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoginAttemptServiceTest {

    private static final String EMAIL = "arthur@example.com";

    /** Relógio controlado pelo teste: dá para "pular" 15 minutos instantaneamente. */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T12:00:00Z");

        void advance(Duration duration) { now = now.plus(duration); }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MutableClock clock = new MutableClock();
    private final LoginAttemptService service = new LoginAttemptService(clock);

    @Test
    void bloqueiaAposCincoFalhas() {
        for (int i = 0; i < 4; i++) {
            service.recordFailure(EMAIL);
        }
        assertFalse(service.isBlocked(EMAIL), "4 falhas ainda não bloqueiam");

        service.recordFailure(EMAIL);
        assertTrue(service.isBlocked(EMAIL), "a 5ª falha bloqueia");
    }

    @Test
    void desbloqueiaQuandoAJanelaExpira() {
        for (int i = 0; i < 5; i++) {
            service.recordFailure(EMAIL);
        }
        clock.advance(LoginAttemptService.WINDOW.plusSeconds(1));
        assertFalse(service.isBlocked(EMAIL));
    }

    @Test
    void loginComSucessoZeraOContador() {
        for (int i = 0; i < 4; i++) {
            service.recordFailure(EMAIL);
        }
        service.recordSuccess(EMAIL);
        service.recordFailure(EMAIL);
        assertFalse(service.isBlocked(EMAIL));
    }

    @Test
    void contadorEhPorEmail() {
        for (int i = 0; i < 5; i++) {
            service.recordFailure(EMAIL);
        }
        assertFalse(service.isBlocked("outra@example.com"));
    }
}
