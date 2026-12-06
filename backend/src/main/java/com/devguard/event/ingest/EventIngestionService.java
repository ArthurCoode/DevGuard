package com.devguard.event.ingest;

import com.devguard.event.apikey.ApiKey;
import com.devguard.event.apikey.ApiKeyService;
import com.devguard.event.ingest.IngestExceptions.EventRejectedException;
import com.devguard.event.ingest.IngestExceptions.InvalidApiKeyException;
import com.devguard.event.ingest.IngestExceptions.PayloadTooLargeException;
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
 * Recebe eventos dos sistemas dos clientes.
 *
 * POR QUE JDBC E NÃO JPA AQUI? Este é o "caminho quente" do produto: pode
 * receber milhares de eventos por segundo. Para cada evento, o JPA criaria uma
 * entidade, rastrearia mudanças e faria flush — trabalho inútil para um dado
 * que só é inserido. Com SQL direto, cada evento custa UM comando no banco.
 * Regra prática: JPA para telas e regras de negócio ricas; SQL direto para
 * caminhos de alto volume e consultas que o ORM expressaria mal.
 *
 * POR QUE NÃO É @Transactional NO MÉTODO TODO? A rejeição precisa ficar
 * gravada MESMO lançando exceção logo depois; uma transação em volta de tudo
 * a desfaria. Por isso a transação é PROGRAMÁTICA (TransactionTemplate) e
 * envolve só o trecho que precisa dela: gravar o evento + atualizar a
 * operação. Os dois acontecem juntos ou nenhum acontece.
 */
@Service
public class EventIngestionService {

    static final int MAX_BODY_BYTES = 256 * 1024;
    static final int MAX_STORED_REJECTED_BODY_CHARS = 16 * 1024;

    /**
     * Idempotência em UM comando, sem condição de corrida.
     *
     * "ON CONFLICT ... DO UPDATE": se já existe um evento com o mesmo
     * (project_id, external_id), em vez de falhar o PostgreSQL só incrementa o
     * contador de duplicatas. Duas requisições idênticas chegando no mesmo
     * milissegundo resultam em 1 evento + 1 duplicata, nunca em 2 eventos.
     *
     * A alternativa ingênua ("SELECT para ver se existe; se não, INSERT")
     * tem uma janela entre o SELECT e o INSERT em que as duas requisições
     * veem "não existe" e as duas inserem.
     *
     * "xmax = 0" é um detalhe interno do PostgreSQL: vale true quando a linha
     * acabou de ser INSERIDA, e false quando o ON CONFLICT a ATUALIZOU.
     * É assim que sabemos se o evento é novo ou duplicado.
     *
     * Primeira escrita vence: uma duplicata não altera o conteúdo do original.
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
     * Mantém o resumo da operação (tabela operations) a cada evento NOVO.
     *
     * EVENTOS CHEGAM FORA DE ORDEM. Em sistemas distribuídos, o evento que
     * aconteceu às 10:00:05 pode chegar depois do que aconteceu às 10:00:07
     * (fila atrasada, retry, rede). Por isso:
     *  - first_event_at usa LEAST e last_event_at usa GREATEST;
     *  - o "último evento" só é trocado se o novo for de fato mais recente.
     * "EXCLUDED" é a linha que TERIA sido inserida — ou seja, os dados do evento novo.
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

    /**
     * Atualizar last_used_at a CADA evento seria uma escrita extra por evento.
     * Atualizamos no máximo uma vez por minuto: precisão suficiente para a tela
     * "usada pela última vez há X", com uma fração do custo.
     */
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

    public EventIngestionService(ApiKeyService apiKeyService, JdbcTemplate jdbc, ObjectMapper objectMapper,
                                 TransactionTemplate transaction) {
        this.apiKeyService = apiKeyService;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.transaction = transaction;
    }

    public record IngestResult(UUID id, String eventId, boolean duplicate) {
    }

    public IngestResult ingest(String rawApiKey, String rawBody, String ipAddress) {
        // 1. Quem está enviando? Sem chave válida não sabemos de qual cliente é
        //    o evento, então nem dá para registrar a rejeição: só 401.
        ApiKey key = apiKeyService.authenticate(rawApiKey).orElseThrow(InvalidApiKeyException::new);
        jdbc.update(TOUCH_API_KEY_SQL, key.getId());

        // 2. Tamanho. Conferido ANTES de interpretar o JSON, para que um corpo
        //    gigante não consuma memória e CPU do servidor.
        if (rawBody == null || rawBody.isBlank()) {
            throw reject(key, "Corpo vazio", List.of("O corpo da requisição deve ser um JSON."), rawBody, ipAddress);
        }
        if (rawBody.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            recordRejection(key, "Evento grande demais", List.of("Máximo: " + MAX_BODY_BYTES / 1024 + " KB."),
                    rawBody, ipAddress);
            throw new PayloadTooLargeException(MAX_BODY_BYTES);
        }

        // 3. JSON válido?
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

        // 4. Regras de negócio do evento.
        Map<String, UUID> environments = environmentsOf(key.getProjectId());
        List<String> errors = EventValidator.validate(event, environments.keySet(), Instant.now());
        if (!errors.isEmpty()) {
            throw reject(key, "Evento inválido", errors, rawBody, ipAddress);
        }

        // 5. Grava o evento (ou conta como duplicata) e atualiza a operação, juntos.
        EventStatus status = EventStatus.parse(event.status()).orElseThrow();
        UUID environmentId = environments.get(event.environment());
        String correlationId = blankToNull(event.correlationId());

        return transaction.execute(tx -> {
            IngestResult result = insertEvent(key, event, status, environmentId, correlationId);
            // Duplicatas NÃO contam de novo na operação (spec 6.5: não contabilizar
            // reenvios como operações/etapas novas).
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
                // O driver do PostgreSQL não aceita Instant direto em setObject;
                // Timestamp é o tipo JDBC clássico para "instante no tempo".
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
