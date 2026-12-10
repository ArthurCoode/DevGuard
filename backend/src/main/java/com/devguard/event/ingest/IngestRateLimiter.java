package com.devguard.event.ingest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Limite de eventos por chave de API ("token bucket"): o balde enche perMinute fichas por minuto e guarda até
 * perMinute. Picos curtos passam; um sistema em loop mandando sem parar recebe 429 com Retry-After.
 *
 * Em memória: com várias instâncias da API, cada uma conta separado (o limite real vira N x perMinute).
 * Para um limite exato entre instâncias, o próximo passo é o mesmo algoritmo no Redis.
 */
@Component
public class IngestRateLimiter {

    private static final long IDLE_NANOS = TimeUnit.MINUTES.toNanos(10);

    private final Map<UUID, Bucket> buckets = new ConcurrentHashMap<>();
    private final int perMinute;
    private final LongSupplier clock;

    @Autowired
    public IngestRateLimiter(@Value("${devguard.ingest.rate-limit.per-minute:1200}") int perMinute) {
        this(perMinute, System::nanoTime);
    }

    IngestRateLimiter(int perMinute, LongSupplier clock) {
        this.perMinute = perMinute;
        this.clock = clock;
    }

    /** 0 = pode passar; maior que 0 = segundos até ter uma ficha de novo. perMinute <= 0 desliga o limite. */
    public long tryAcquire(UUID apiKeyId) {
        if (perMinute <= 0) {
            return 0;
        }
        long now = clock.getAsLong();
        return buckets.computeIfAbsent(apiKeyId, id -> new Bucket(perMinute, now)).take(perMinute, now);
    }

    /** Chaves sem uso há 10 minutos saem da memória (o balde delas estaria cheio de qualquer jeito). */
    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    public void evictIdle() {
        long now = clock.getAsLong();
        buckets.entrySet().removeIf(entry -> now - entry.getValue().lastSeen() > IDLE_NANOS);
    }

    int trackedKeys() {
        return buckets.size();
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefill;
        private long lastSeen;

        Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefill = now;
            this.lastSeen = now;
        }

        synchronized long take(int perMinute, long now) {
            double perNano = perMinute / (double) TimeUnit.MINUTES.toNanos(1);
            tokens = Math.min(perMinute, tokens + (now - lastRefill) * perNano);
            lastRefill = now;
            lastSeen = now;
            if (tokens >= 1) {
                tokens -= 1;
                return 0;
            }
            long nanosUntilOne = (long) Math.ceil((1 - tokens) / perNano);
            return Math.max(1, TimeUnit.NANOSECONDS.toSeconds(nanosUntilOne + TimeUnit.SECONDS.toNanos(1) - 1));
        }

        synchronized long lastSeen() {
            return lastSeen;
        }
    }
}
