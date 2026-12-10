package com.devguard.event.ingest;

import com.devguard.event.apikey.ApiKey;
import com.devguard.event.apikey.ApiKeyService;
import com.devguard.event.ingest.IngestExceptions.EventRejectedException;
import com.devguard.event.ingest.IngestExceptions.InvalidApiKeyException;
import com.devguard.event.ingest.IngestExceptions.PayloadTooLargeException;
import com.devguard.shared.web.ApiExceptions.TooManyRequestsException;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * JDBC e não JPA: caminho de alto volume, um comando por evento.
 * Transação programática: a rejeição precisa ficar gravada mesmo lançando exceção,
 * então só o trecho evento + operação fica numa transação.
 */
@Service
public class EventIngestionService {

    static final int MAX_BODY_BYTES = 256 * 1024;
    static final int MAX_STORED_REJECTED_BODY_CHARS = 16 * 1024;

    /**
     * Idempotência num comando só: ON CONFLICT incrementa as duplicatas em vez de falhar.
     * "SELECT e depois INSERT" deixaria duas requisições iguais inserirem as duas.
     * xmax = 0 é true quando a linha foi INSERIDA (evento novo) e false quando o ON CONFLICT a atualizou.
     * Primeira escrita vence: a duplicata não altera o original.
     */
    private static final String INSERT_EVENT_SQL = """
            INSERT INTO events (organization_id, project_id, environment_id, external_id, name, source,
                                correlation_id, status, error_message, occurred_at, payload, metadata, api_key_id)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?)
            ON CONFLICT (project_id, external_id) DO UPDATE
                SET duplicate_count = events.duplicate_count + 1,
                    last_duplicate_at = now()
            RETURNING id, (xmax = 0) AS inserted
            """;

    /**
     * Eventos chegam fora de ordem (fila, retry, rede): LEAST/GREATEST nas datas, e o "último evento"
     * só é trocado se o novo for de fato mais recente. EXCLUDED é a linha que teria sido inserida.
     */
    private static final String UPSERT_OPERATION_SQL = """
            INSERT INTO operations (organization_id, project_id, environment_id, correlation_id,
                                    first_event_at, last_event_at, event_count, failure_count,
                                    last_event_name, last_event_source)
            VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, ?)
            ON CONFLICT (project_id, correlation_id) DO UPDATE SET
                first_event_at    = LEAST(operations.first_event_at, EXCLUDED.first_event_at),
                last_event_at     = GREATEST(operations.last_event_at, EXCLUDED.last_event_at),
                event_count       = operations.event_count + 1,
                failure_count     = operations.failure_count + EXCLUDED.failure_count,
                last_event_name   = CASE WHEN EXCLUDED.last_event_at >= operations.last_event_at
                                         THEN EXCLUDED.last_event_name ELSE operations.last_event_name END,
                last_event_source = CASE WHEN EXCLUDED.last_event_at >= operations.last_event_at
                                         THEN EXCLUDED.last_event_source ELSE operations.last_event_source END,
                updated_at        = now()
            """;

    private static final String INSERT_REJECTION_SQL = """
            INSERT INTO rejected_events (organization_id, project_id, api_key_id, reason, errors, raw_body, ip_address)
            VALUES (?, ?, ?, ?, ?::jsonb, ?, ?)
            """;

    /** No máximo uma escrita por minuto, em vez de uma por evento. */
    private static final String TOUCH_API_KEY_SQL = """
            UPDATE api_keys SET last_used_at = now()
            WHERE id = ? AND (last_used_at IS NULL OR last_used_at < now() - interval '1 minute')
            """;

    private static final String ENVIRONMENTS_SQL =
            "SELECT slug, id FROM environments WHERE project_id = ?";

    private final ApiKeyService apiKeyService;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transaction;
    private final IngestRateLimiter rateLimiter;
    private final MeterRegistry meters;

    public EventIngestionService(ApiKeyService apiKeyService, JdbcTemplate jdbc, ObjectMapper objectMapper,
                                 TransactionTemplate transaction, IngestRateLimiter rateLimiter,
                                 MeterRegistry meters) {
        this.apiKeyService = apiKeyService;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.transaction = transaction;
        this.rateLimiter = rateLimiter;
        this.meters = meters;
    }

    public record IngestResult(UUID id, String eventId, boolean duplicate) {
    }

    /**
     * Conta cada resultado em devguard.ingest.events{result=...}: no Prometheus dá para ver, por exemplo,
     * a taxa de rejeitados subir depois de um deploy de um cliente.
     */
    public IngestResult ingest(String rawApiKey, String rawBody, String ipAddress) {
        try {
            IngestResult result = doIngest(rawApiKey, rawBody, ipAddress);
            count(result.duplicate() ? "duplicate" : "accepted");
            return result;
        } catch (InvalidApiKeyException e) {
            count("invalid_key");
            throw e;
        } catch (TooManyRequestsException e) {
            count("rate_limited");
            throw e;
        } catch (EventRejectedException | PayloadTooLargeException e) {
            count("rejected");
            throw e;
        }
    }

    private void count(String result) {
        meters.counter("devguard.ingest.events", "result", result).increment();
    }

    private IngestResult doIngest(String rawApiKey, String rawBody, String ipAddress) {
        // Sem chave válida não se sabe de qual cliente é o evento, então nem a rejeição é gravada: só 401.
        ApiKey key = apiKeyService.authenticate(rawApiKey).orElseThrow(InvalidApiKeyException::new);
        // Depois da chave (o limite é por cliente) e antes de qualquer escrita: excesso não custa nada ao banco.
        long retryAfter = rateLimiter.tryAcquire(key.getId());
        if (retryAfter > 0) {
            throw new TooManyRequestsException(
                    "Limite de eventos por minuto desta chave atingido. Tente de novo em " + retryAfter + " s.", retryAfter);
        }
        jdbc.update(TOUCH_API_KEY_SQL, key.getId());

        // Tamanho conferido antes de interpretar o JSON: um corpo gigante não chega a consumir memória.
        if (rawBody == null || rawBody.isBlank()) {
            throw reject(key, "Corpo vazio", List.of("O corpo da requisição deve ser um JSON."), rawBody, ipAddress);
        }
        if (rawBody.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            recordRejection(key, "Evento grande demais", List.of("Máximo: " + MAX_BODY_BYTES / 1024 + " KB."),
                    rawBody, ipAddress);
            throw new PayloadTooLargeException(MAX_BODY_BYTES);
        }

        IngestEventRequest event;
        try {
            event = objectMapper.readValue(rawBody, IngestEventRequest.class);
        } catch (JacksonException e) {
            throw reject(key, "JSON inválido",
                    List.of("Não foi possível interpretar o JSON: " + e.getMessage()), rawBody, ipAddress);
        }
        if (event == null) { // o corpo era literalmente "null"
            throw reject(key, "JSON inválido", List.of("O corpo deve ser um objeto JSON."), rawBody, ipAddress);
        }

        Map<String, UUID> environments = environmentsOf(key.getProjectId());
        List<String> errors = EventValidator.validate(event, environments.keySet(), Instant.now());
        if (!errors.isEmpty()) {
            throw reject(key, "Evento inválido", errors, rawBody, ipAddress);
        }

        EventStatus status = EventStatus.parse(event.status()).orElseThrow();
        UUID environmentId = environments.get(event.environment());
        String correlationId = blankToNull(event.correlationId());

        return transaction.execute(tx -> {
            IngestResult result = insertEvent(key, event, status, environmentId, correlationId);
            // Duplicatas não contam de novo na operação.
            if (!result.duplicate() && correlationId != null) {
                jdbc.update(UPSERT_OPERATION_SQL,
                        key.getOrganizationId(), key.getProjectId(), environmentId, correlationId,
                        Timestamp.from(event.occurredAt()), Timestamp.from(event.occurredAt()),
                        status == EventStatus.FAILURE ? 1 : 0,
                        event.name(), event.source());
            }
            return result;
        });
    }

    private IngestResult insertEvent(ApiKey key, IngestEventRequest event, EventStatus status,
                                     UUID environmentId, String correlationId) {
        return jdbc.queryForObject(INSERT_EVENT_SQL,
                (rs, row) -> new IngestResult(rs.getObject("id", UUID.class), event.eventId(), !rs.getBoolean("inserted")),
                key.getOrganizationId(),
                key.getProjectId(),
                environmentId,
                event.eventId(),
                event.name(),
                event.source(),
                correlationId,
                status.name(),
                blankToNull(event.errorMessage()),
                // O driver do PostgreSQL não aceita Instant em setObject.
                Timestamp.from(event.occurredAt()),
                toJson(event.payload()),
                toJson(event.metadata()),
                key.getId());
    }

    private Map<String, UUID> environmentsOf(UUID projectId) {
        return jdbc.query(ENVIRONMENTS_SQL, (rs, row) -> Map.entry(rs.getString("slug"), rs.getObject("id", UUID.class)),
                        projectId)
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private EventRejectedException reject(ApiKey key, String reason, List<String> errors, String rawBody,
                                          String ipAddress) {
        recordRejection(key, reason, errors, rawBody, ipAddress);
        return new EventRejectedException(reason, errors);
    }

    private void recordRejection(ApiKey key, String reason, List<String> errors, String rawBody, String ipAddress) {
        String storedBody = rawBody == null || rawBody.length() <= MAX_STORED_REJECTED_BODY_CHARS
                ? rawBody
                : rawBody.substring(0, MAX_STORED_REJECTED_BODY_CHARS) + "…[truncado]";
        jdbc.update(INSERT_REJECTION_SQL, key.getOrganizationId(), key.getProjectId(), key.getId(), reason,
                objectMapper.writeValueAsString(errors), storedBody, ipAddress);
    }

    private String toJson(Map<String, Object> value) {
        return value == null ? null : objectMapper.writeValueAsString(value);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
