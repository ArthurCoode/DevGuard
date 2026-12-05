package com.devguard.auth;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Proteção contra tentativas excessivas de login (spec 3.2).
 *
 * Regra: 5 falhas para o mesmo e-mail dentro de 15 minutos bloqueiam novas
 * tentativas até a janela expirar. Um login bem-sucedido zera o contador.
 *
 * LIMITAÇÃO CONSCIENTE: o contador vive na memória desta instância. Com duas
 * instâncias da API atrás de um balanceador, cada uma teria seu próprio
 * contador e o atacante ganharia o dobro de tentativas. Quando o Redis entrar
 * (Fase 1), este estado vai para lá e passa a ser compartilhado.
 */
@Service
public class LoginAttemptService {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);

    private final Map<String, Attempts> attemptsByEmail = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginAttemptService() {
        this(Clock.systemUTC());
    }

    /** Construtor para testes: permite "avançar o relógio" sem esperar 15 minutos. */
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
