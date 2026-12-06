package com.devguard.event.sequence;

import com.devguard.event.sequence.SequenceEvaluator.Evaluation;
import com.devguard.event.sequence.SequenceEvaluator.ExpectedStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Job que compara as operações com as sequências esperadas e grava o
 * resultado (IN_PROGRESS, COMPLETED, COMPLETED_LATE ou STALLED).
 *
 * POR QUE UM JOB, E NÃO AVALIAR NA HORA EM QUE O EVENTO CHEGA?
 * Porque o problema que queremos detectar é justamente a AUSÊNCIA de evento.
 * Se a nota fiscal nunca chegar, não existe requisição nenhuma para disparar
 * a avaliação. Só um processo que roda sozinho, de tempos em tempos, percebe
 * que "o prazo venceu e nada chegou".
 *
 * QUAIS OPERAÇÕES ELE AVALIA? Só as que podem ter mudado:
 *   - nunca avaliadas, ou que receberam evento depois da última avaliação;
 *   - em andamento cujo próximo prazo já venceu.
 * Uma operação concluída e sem eventos novos nunca é reavaliada.
 */
@Component
public class SequenceEvaluationJob {

    private static final Logger log = LoggerFactory.getLogger(SequenceEvaluationJob.class);

    static final int BATCH_SIZE = 200;

    /**
     * FOR UPDATE SKIP LOCKED: trava as operações do lote e PULA as que outra
     * transação já travou. Se a API rodar em 3 servidores, os 3 executam o job
     * ao mesmo tempo, e cada um pega um lote diferente — sem processar nada
     * duas vezes e sem ninguém ficar esperando. É o padrão clássico para
     * "fila de trabalho" em cima do PostgreSQL.
     *
     * O EXISTS limita a busca a projetos que têm alguma sequência ativa.
     */
    private static final String CANDIDATES_SQL = """
            SELECT o.id, o.project_id, o.correlation_id
            FROM operations o
            WHERE EXISTS (SELECT 1 FROM sequences s WHERE s.project_id = o.project_id AND s.enabled)
              AND (o.evaluated_at IS NULL
                   OR o.updated_at > o.evaluated_at
                   OR (o.sequence_status = 'IN_PROGRESS' AND o.next_deadline_at <= now()))
            ORDER BY o.updated_at
            LIMIT ?
            FOR UPDATE OF o SKIP LOCKED
            """;

    private static final String SEQUENCES_SQL = """
            SELECT s.id, s.trigger_event, st.position, st.event_name, st.max_delay_seconds
            FROM sequences s
            JOIN sequence_steps st ON st.sequence_id = s.id
            WHERE s.project_id = ? AND s.enabled
            ORDER BY s.id, st.position
            """;

    /** Quando cada TIPO de evento aconteceu pela primeira vez nesta operação. */
    private static final String FIRST_OCCURRENCES_SQL = """
            SELECT name, min(occurred_at) AS first_at
            FROM events
            WHERE project_id = ? AND correlation_id = ?
            GROUP BY name
            """;

    private static final String SAVE_RESULT_SQL = """
            UPDATE operations
            SET sequence_id = ?, sequence_status = ?, missing_step = ?, late_steps = ?::jsonb,
                next_deadline_at = ?, evaluated_at = now()
            WHERE id = ?
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final ObjectMapper objectMapper;

    public SequenceEvaluationJob(JdbcTemplate jdbc, TransactionTemplate transaction, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.objectMapper = objectMapper;
    }

    record Candidate(UUID id, UUID projectId, String correlationId) {
    }

    record SequenceDefinition(UUID id, String triggerEvent, List<ExpectedStep> steps) {
    }

    /**
     * fixedDelay = o intervalo conta a partir do FIM da execução anterior.
     * Se uma rodada demorar mais que o intervalo, a próxima não começa por
     * cima dela (com fixedRate, poderiam se sobrepor).
     */
    @Scheduled(initialDelayString = "${devguard.sequences.initial-delay-ms:10000}",
            fixedDelayString = "${devguard.sequences.interval-ms:30000}")
    public void scheduledRun() {
        int total = 0;
        int processed;
        do {
            processed = runOnce();
            total += processed;
        } while (processed == BATCH_SIZE); // lote cheio: pode haver mais
        if (total > 0) {
            log.info("Sequências: {} operação(ões) avaliada(s)", total);
        }
    }

    /** Avalia UM lote, numa transação. Devolve quantas operações processou. Público para os testes. */
    public int runOnce() {
        Integer processed = transaction.execute(tx -> {
            List<Candidate> candidates = jdbc.query(CANDIDATES_SQL,
                    (rs, i) -> new Candidate(rs.getObject("id", UUID.class), rs.getObject("project_id", UUID.class),
                            rs.getString("correlation_id")),
                    BATCH_SIZE);

            Map<UUID, List<SequenceDefinition>> sequencesByProject = new HashMap<>();
            Instant now = Instant.now();
            for (Candidate candidate : candidates) {
                List<SequenceDefinition> sequences =
                        sequencesByProject.computeIfAbsent(candidate.projectId(), this::loadSequences);
                evaluate(candidate, sequences, now);
            }
            return candidates.size();
        });
        return processed == null ? 0 : processed;
    }

    private void evaluate(Candidate candidate, List<SequenceDefinition> sequences, Instant now) {
        Map<String, Instant> firstOccurrences = new HashMap<>();
        jdbc.query(FIRST_OCCURRENCES_SQL, rs -> {
            firstOccurrences.put(rs.getString("name"), rs.getObject("first_at", OffsetDateTime.class).toInstant());
        }, candidate.projectId(), candidate.correlationId());

        Optional<SequenceDefinition> match = pickSequence(sequences, firstOccurrences);
        if (match.isEmpty()) {
            // A operação não começa com nenhum gatilho conhecido: marcamos como
            // avaliada (sem sequência) para não reprocessá-la à toa.
            jdbc.update(SAVE_RESULT_SQL, null, null, null, null, null, candidate.id());
            return;
        }

        Evaluation result = SequenceEvaluator.evaluate(match.get().steps(), firstOccurrences, now);
        jdbc.update(SAVE_RESULT_SQL,
                match.get().id(),
                result.status().name(),
                result.missingStep(),
                result.lateSteps().isEmpty() ? null : objectMapper.writeValueAsString(result.lateSteps()),
                result.nextDeadline() == null ? null : Timestamp.from(result.nextDeadline()),
                candidate.id());
    }

    /**
     * Se a operação contiver gatilhos de mais de uma sequência, vale a que
     * começou primeiro.
     */
    static Optional<SequenceDefinition> pickSequence(List<SequenceDefinition> sequences,
                                                     Map<String, Instant> firstOccurrences) {
        return sequences.stream()
                .filter(s -> firstOccurrences.containsKey(s.triggerEvent()))
                .min(Comparator.comparing(s -> firstOccurrences.get(s.triggerEvent())));
    }

    private List<SequenceDefinition> loadSequences(UUID projectId) {
        Map<UUID, String> triggers = new LinkedHashMap<>();
        Map<UUID, List<ExpectedStep>> steps = new LinkedHashMap<>();
        jdbc.query(SEQUENCES_SQL, rs -> {
            UUID id = rs.getObject("id", UUID.class);
            triggers.put(id, rs.getString("trigger_event"));
            steps.computeIfAbsent(id, k -> new ArrayList<>()).add(new ExpectedStep(
                    rs.getInt("position"), rs.getString("event_name"), rs.getInt("max_delay_seconds")));
        }, projectId);

        List<SequenceDefinition> result = new ArrayList<>();
        triggers.forEach((id, trigger) -> result.add(new SequenceDefinition(id, trigger, steps.get(id))));
        return result;
    }
}
