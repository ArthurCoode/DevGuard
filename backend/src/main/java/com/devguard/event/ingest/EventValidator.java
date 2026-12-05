package com.devguard.event.ingest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Valida um evento recebido e devolve TODOS os problemas encontrados.
 *
 * Classe pura: recebe o "agora" e os ambientes conhecidos como parâmetros,
 * em vez de consultar relógio e banco. Assim o teste controla exatamente o
 * cenário ("e se o evento vier 6 minutos no futuro?") sem truques.
 */
public final class EventValidator {

    static final int MAX_ID_LENGTH = 200;
    static final int MAX_NAME_LENGTH = 200;
    static final int MAX_SOURCE_LENGTH = 120;
    static final int MAX_ERROR_MESSAGE_LENGTH = 4000;

    /**
     * Tolerância para relógios dessincronizados. Servidores diferentes nunca
     * têm exatamente a mesma hora; um evento "1 minuto no futuro" quase sempre
     * é isso. Já 1 hora no futuro indica relógio quebrado ou dado errado.
     */
    static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);

    /** Nomes no estilo "order.created", "payment.approved", "erp:invoice_created". */
    private static final Pattern NAME_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:-]*$");

    private EventValidator() {
    }

    public static List<String> validate(IngestEventRequest event, Set<String> knownEnvironments, Instant now) {
        List<String> errors = new ArrayList<>();

        requireText(errors, "eventId", event.eventId(), MAX_ID_LENGTH);
        requireText(errors, "source", event.source(), MAX_SOURCE_LENGTH);

        if (requireText(errors, "name", event.name(), MAX_NAME_LENGTH)
                && !NAME_PATTERN.matcher(event.name()).matches()) {
            errors.add("name: use apenas letras, números e . _ : - (ex.: order.created).");
        }

        if (requireText(errors, "environment", event.environment(), 60)
                && !knownEnvironments.contains(event.environment())) {
            errors.add("environment: '" + event.environment() + "' não existe neste projeto. Ambientes válidos: "
                    + knownEnvironments.stream().sorted().toList() + ".");
        }

        if (event.correlationId() != null && event.correlationId().length() > MAX_ID_LENGTH) {
            errors.add("correlationId: máximo de " + MAX_ID_LENGTH + " caracteres.");
        }

        if (event.occurredAt() == null) {
            errors.add("occurredAt: obrigatório, no formato ISO-8601 (ex.: 2026-12-05T13:02:26Z).");
        } else if (event.occurredAt().isAfter(now.plus(MAX_CLOCK_SKEW))) {
            errors.add("occurredAt: está mais de " + MAX_CLOCK_SKEW.toMinutes()
                    + " minutos no futuro. Verifique o relógio do sistema de origem.");
        }

        if (EventStatus.parse(event.status()).isEmpty()) {
            errors.add("status: use 'success' ou 'failure'.");
        }

        if (event.errorMessage() != null && event.errorMessage().length() > MAX_ERROR_MESSAGE_LENGTH) {
            errors.add("errorMessage: máximo de " + MAX_ERROR_MESSAGE_LENGTH + " caracteres.");
        }

        return errors;
    }

    /** Registra erro se o campo estiver vazio ou longo demais. Devolve true se o valor é utilizável. */
    private static boolean requireText(List<String> errors, String field, String value, int maxLength) {
        if (value == null || value.isBlank()) {
            errors.add(field + ": obrigatório.");
            return false;
        }
        if (value.length() > maxLength) {
            errors.add(field + ": máximo de " + maxLength + " caracteres.");
            return false;
        }
        return true;
    }
}
