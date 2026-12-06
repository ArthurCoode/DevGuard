package com.devguard.integrity.run;

import com.devguard.integrity.rule.IntegrityComparator.Finding;
import com.devguard.integrity.rule.IntegrityRuleRepository.RuleRow;
import com.devguard.integrity.run.DivergenceSync.Existing;
import com.devguard.integrity.run.DivergenceSync.Insert;
import com.devguard.integrity.run.DivergenceSync.Plan;
import com.devguard.integrity.run.DivergenceSync.Reappear;
import com.devguard.integrity.run.DivergenceSync.Refresh;
import com.devguard.integrity.run.DivergenceSync.Status;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lado "máquina" das divergências: aplica no banco o plano do DivergenceSync.
 * O lado "gente" (status, responsável, comentários) fica em integrity.divergence.
 *
 * Tudo em batchUpdate: uma execução pode ter milhares de achados, e mandar um
 * UPDATE por vez seria milhares de idas e voltas ao banco.
 */
@Repository
public class DivergenceRepository {

    private final JdbcTemplate jdbc;

    public DivergenceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Existing> loadExisting(UUID ruleId) {
        Map<String, Existing> existing = new HashMap<>();
        jdbc.query("SELECT id, fingerprint, status, still_present FROM divergences WHERE rule_id = ?", rs -> {
            existing.put(rs.getString("fingerprint"), new Existing(rs.getObject("id", UUID.class),
                    Status.valueOf(rs.getString("status")), rs.getBoolean("still_present")));
        }, ruleId);
        return existing;
    }

    /** Executa o plano. Chamado dentro da transação do IntegrityRunner. */
    public void apply(Plan plan, RuleRow rule, UUID runId) {
        insert(plan.inserts(), rule, runId);
        refresh(plan.refreshes(), runId);
        reappear(plan.reappeared(), runId);
        clear(plan.cleared());
    }

    private void insert(List<Insert> inserts, RuleRow rule, UUID runId) {
        List<Object[]> rows = new ArrayList<>();
        List<Object[]> events = new ArrayList<>();
        for (Insert insert : inserts) {
            // UUID gerado aqui (e não pelo banco): batchUpdate não devolve os ids
            // gerados, e precisamos deles para gravar o evento DETECTED.
            UUID id = UUID.randomUUID();
            Finding f = insert.finding();
            rows.add(new Object[]{id, rule.organizationId(), rule.projectId(), rule.id(), insert.fingerprint(),
                    f.type().name(), insert.severity().name(), cut(f.key(), 500), cut(f.field(), 300),
                    cut(f.leftValue(), 2000), cut(f.rightValue(), 2000), cut(f.message(), 1000), runId});
            events.add(new Object[]{id, "DETECTED", null, Status.NEW.name()});
        }
        jdbc.batchUpdate("""
                INSERT INTO divergences (id, organization_id, project_id, rule_id, fingerprint, type, severity,
                                         record_key, field, left_value, right_value, message, last_run_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, rows);
        insertEvents(events);
    }

    /** Continua presente: atualiza valores (podem ter mudado), última vez vista e contagem. */
    private void refresh(List<Refresh> refreshes, UUID runId) {
        List<Object[]> rows = new ArrayList<>();
        for (Refresh refresh : refreshes) {
            Finding f = refresh.finding();
            rows.add(new Object[]{cut(f.leftValue(), 2000), cut(f.rightValue(), 2000), cut(f.message(), 1000), runId,
                    refresh.id()});
        }
        jdbc.batchUpdate("""
                UPDATE divergences
                SET left_value = ?, right_value = ?, message = ?, last_run_id = ?, last_seen_at = now(),
                    occurrence_count = occurrence_count + 1, still_present = TRUE, cleared_at = NULL
                WHERE id = ?
                """, rows);
    }

    private void reappear(List<Reappear> reappeared, UUID runId) {
        List<Object[]> rows = new ArrayList<>();
        List<Object[]> events = new ArrayList<>();
        for (Reappear r : reappeared) {
            Finding f = r.finding();
            rows.add(new Object[]{cut(f.leftValue(), 2000), cut(f.rightValue(), 2000), cut(f.message(), 1000), runId,
                    r.reopen(), r.reopen(), r.reopen(), r.reopen(), r.id()});
            events.add(new Object[]{r.id(), "REAPPEARED", r.previousStatus().name(),
                    r.reopen() ? Status.NEW.name() : r.previousStatus().name()});
        }
        jdbc.batchUpdate("""
                UPDATE divergences
                SET left_value = ?, right_value = ?, message = ?, last_run_id = ?, last_seen_at = now(),
                    occurrence_count = occurrence_count + 1, still_present = TRUE, cleared_at = NULL,
                    status = CASE WHEN ? THEN 'NEW' ELSE status END,
                    resolution_note = CASE WHEN ? THEN NULL ELSE resolution_note END,
                    resolved_at = CASE WHEN ? THEN NULL ELSE resolved_at END,
                    resolved_by_user_id = CASE WHEN ? THEN NULL ELSE resolved_by_user_id END,
                    updated_at = now()
                WHERE id = ?
                """, rows);
        insertEvents(events);
    }

    private void clear(List<UUID> cleared) {
        List<Object[]> rows = new ArrayList<>();
        List<Object[]> events = new ArrayList<>();
        for (UUID id : cleared) {
            rows.add(new Object[]{id});
            events.add(new Object[]{id, "CLEARED", null, null});
        }
        jdbc.batchUpdate("UPDATE divergences SET still_present = FALSE, cleared_at = now() WHERE id = ?", rows);
        insertEvents(events);
    }

    /** actor_user_id NULL: quem fez foi a própria DevGuard. */
    private void insertEvents(List<Object[]> events) {
        jdbc.batchUpdate("""
                INSERT INTO divergence_events (divergence_id, action, from_status, to_status)
                VALUES (?, ?, ?, ?)
                """, events);
    }

    /** As colunas têm limite: um valor gigante numa célula não pode derrubar a execução inteira. */
    static String cut(String value, int max) {
        return IntegrityRunRepository.truncate(value, max);
    }
}
