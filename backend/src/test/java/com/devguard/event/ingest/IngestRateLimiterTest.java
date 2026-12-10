package com.devguard.event.ingest;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class IngestRateLimiterTest {

    private final AtomicLong now = new AtomicLong(0);

    private void advanceSeconds(double seconds) {
        now.addAndGet((long) (seconds * TimeUnit.SECONDS.toNanos(1)));
    }

    @Test
    void deixaPassarOPicoERecusaODepoisComRetryAfter() {
        IngestRateLimiter limiter = new IngestRateLimiter(60, now::get); // 1 por segundo, balde de 60
        UUID key = UUID.randomUUID();
        for (int i = 0; i < 60; i++) {
            assertThat(limiter.tryAcquire(key)).isZero();
        }
        assertThat(limiter.tryAcquire(key)).isEqualTo(1);

        advanceSeconds(1);
        assertThat(limiter.tryAcquire(key)).isZero();
        assertThat(limiter.tryAcquire(key)).isPositive();
    }

    @Test
    void cadaChaveTemOProprioBalde() {
        IngestRateLimiter limiter = new IngestRateLimiter(2, now::get);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        limiter.tryAcquire(a);
        limiter.tryAcquire(a);
        assertThat(limiter.tryAcquire(a)).isEqualTo(30); // 2 por minuto: uma ficha a cada 30 s
        assertThat(limiter.tryAcquire(b)).isZero();
    }

    @Test
    void baldeNaoPassaDaCapacidadeMesmoParadoMuitoTempo() {
        IngestRateLimiter limiter = new IngestRateLimiter(3, now::get);
        UUID key = UUID.randomUUID();
        limiter.tryAcquire(key);
        advanceSeconds(3600);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire(key)).isZero();
        }
        assertThat(limiter.tryAcquire(key)).isPositive();
    }

    @Test
    void zeroDesligaEChavesParadasSaemDaMemoria() {
        IngestRateLimiter off = new IngestRateLimiter(0, now::get);
        UUID key = UUID.randomUUID();
        for (int i = 0; i < 10_000; i++) {
            assertThat(off.tryAcquire(key)).isZero();
        }

        IngestRateLimiter limiter = new IngestRateLimiter(10, now::get);
        limiter.tryAcquire(UUID.randomUUID());
        limiter.tryAcquire(UUID.randomUUID());
        advanceSeconds(11 * 60);
        limiter.tryAcquire(key);
        limiter.evictIdle();
        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }
}
