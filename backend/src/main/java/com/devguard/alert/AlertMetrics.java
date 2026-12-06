package com.devguard.alert;

import com.devguard.alert.AlertPolicy.Type;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * "Medir" cada tipo de regra: uma contagem dentro da janela de tempo.
 *
 * Por que separar isto do job? O job decide O QUE FAZER com o número
 * (abrir, manter, resolver); esta classe só sabe CALCULAR o número.
 * Cada consulta usa um índice que já existia nas fases anteriores:
 *   - events          -> ix_events_project_received (project_id, received_at)
 *   - rejected_events -> ix_rejected_events_project_received
 *   - operations      -> ix_operations_project_sequence_status
 *
 * Janela por received_at (quando CHEGOU aqui), não occurred_at: um alerta
 * responde "o que está acontecendo agora na DevGuard". Um evento antigo
 * reenviado hoje não deve parecer um pico de falhas de ontem.
 */
@Component
public class AlertMetrics {

    /** Quantos ids de exemplo guardar no alerta, para o usuário clicar e investigar. */
    static final int SAMPLE_SIZE = 5;

    /**
     * Operações que FICARAM paradas dentro da janela. evaluated_at marca quando
     * o job de sequências concluiu que ela parou (operação parada sem evento
     * novo não é reavaliada, então o valor não "anda" sozinho).
     */
    private static final String STALLED_COUNT_SQL = """
            SELECT count(*) FROM operations
            WHERE project_id = ? AND sequence_status = 'STALLED' AND evaluated_at >= ?
            """;

    private static final String STALLED_SAMPLE_SQL = """
            SELECT correlation_id FROM operations
            WHERE project_id = ? AND sequence_status = 'STALLED' AND evaluated_at >= ?
            ORDER BY evaluated_at DESC
            LIMIT ?
            """;

    private static final String FAILURES_SQL = """
            SELECT count(*) FROM events
            WHERE project_id = ? AND received_at >= ? AND status = 'FAILURE'
            """;

    private static final String REJECTED_SQL = """
            SELECT count(*) FROM rejected_events
            WHERE project_id = ? AND received_at >= ?
            """;

    private static final String EVENTS_SQL = """
            SELECT count(*) FROM events
            WHERE project_id = ? AND received_at >= ?
            """;

    private final JdbcTemplate jdbc;

    public AlertMetrics(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** O número medido + detalhes que vão junto no alerta (JSON). */
    public record Measurement(long value, Map<String, Object> details) {
    }

    public Measurement measure(Type type, UUID projectId, int windowMinutes, Instant now) {
        Timestamp since = Timestamp.from(now.minusSeconds(windowMinutes * 60L));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("windowMinutes", windowMinutes);

        long value = switch (type) {
            case OPERATIONS_STALLED -> {
                long count = count(STALLED_COUNT_SQL, projectId, since);
                if (count > 0) {
                    List<String> sample = jdbc.queryForList(STALLED_SAMPLE_SQL, String.class,
                            projectId, since, SAMPLE_SIZE);
                    details.put("sampleCorrelationIds", sample);
                }
                yield count;
            }
            case FAILURE_SPIKE -> count(FAILURES_SQL, projectId, since);
            case REJECTED_EVENTS -> count(REJECTED_SQL, projectId, since);
            case NO_EVENTS -> count(EVENTS_SQL, projectId, since);
        };
        details.put("value", value);
        return new Measurement(value, details);
    }

    private long count(String sql, UUID projectId, Timestamp since) {
        Long result = jdbc.queryForObject(sql, Long.class, projectId, since);
        return result == null ? 0 : result;
    }
}
