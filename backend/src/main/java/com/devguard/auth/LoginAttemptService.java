package com.devguard.auth;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Limitação: o contador vive na memória desta instância; com várias instâncias, cada uma conta separado. */
@Service
public class LoginAttemptService {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);

    private final Map<String, Attempts> attemptsByEmail = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginAttemptService() {
        this(Clock.systemUTC());
    }

    /** Construtor para testes, com relógio controlável. */
    LoginAttemptService(Clock clock) {
        this.clock = clock;
    }

    public boolean isBlocked(String email) {
        Attempts attempts = attemptsByEmail.get(email);
        if (attempts == null) {
            return false;
        }
        if (attempts.isExpired(clock.instant())) {
            attemptsByEmail.remove(email);
            return false;
        }
        return attempts.failures() >= MAX_FAILURES;
    }

    public void recordFailure(String email) {
        Instant now = clock.instant();
        // compute() é atômico no ConcurrentHashMap: duas requisições simultâneas
        // não conseguem "perder" uma contagem.
        attemptsByEmail.compute(email, (key, current) ->
                current == null || current.isExpired(now)
                        ? new Attempts(1, now)
                        : new Attempts(current.failures() + 1, current.windowStart()));
    }

    public void recordSuccess(String email) {
        attemptsByEmail.remove(email);
    }

    private record Attempts(int failures, Instant windowStart) {
        boolean isExpired(Instant now) {
            return now.isAfter(windowStart.plus(WINDOW));
        }
    }
}
