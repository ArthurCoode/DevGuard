package com.devguard.integrity.run;

import com.devguard.integrity.rule.IntegrityComparator;
import com.devguard.integrity.rule.IntegrityComparator.Result;
import com.devguard.integrity.rule.IntegrityRuleRepository.RuleRow;
import com.devguard.integrity.rule.RuleSpec;
import com.devguard.integrity.rule.RuleSpec.Comparison;
import com.devguard.integrity.run.DivergenceSync.Plan;
import com.devguard.integrity.run.IntegrityRunRepository.RunStats;
import com.devguard.integrity.source.DataSourceRepository;
import com.devguard.integrity.source.DataSourceRepository.SourceRow;
import com.devguard.integrity.source.SourceReader;
import com.devguard.integrity.source.SourceReader.SourceReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Executa UMA regra já reivindicada (execução RUNNING criada):
 *
 *   1. lê as duas fontes          — FORA de transação
 *   2. compara (hash join)        — em memória, sem banco
 *   3. grava divergências + fim   — numa transação curta
 *
 * POR QUE LER FORA DA TRANSAÇÃO? A leitura do banco do cliente pode levar
 * dezenas de segundos. Uma transação aberta no NOSSO banco durante esse tempo
 * prenderia uma conexão do pool (o Hikari tem 10 por padrão) e seguraria
 * travas à toa. Transação boa é transação curta.
 *
 * NUNCA lança exceção: qualquer falha vira uma execução FAILED com a
 * mensagem. Um problema numa regra não pode derrubar o job das outras.
 */
@Component
public class IntegrityRunner {

    private static final Logger log = LoggerFactory.getLogger(IntegrityRunner.class);

    private final DataSourceRepository sourceRepository;
    private final SourceReader reader;
    private final IntegrityRunRepository runRepository;
    private final DivergenceRepository divergenceRepository;
    private final TransactionTemplate transaction;

    public IntegrityRunner(DataSourceRepository sourceRepository, SourceReader reader,
                           IntegrityRunRepository runRepository, DivergenceRepository divergenceRepository,
                           TransactionTemplate transaction) {
        this.sourceRepository = sourceRepository;
        this.reader = reader;
        this.runRepository = runRepository;
        this.divergenceRepository = divergenceRepository;
        this.transaction = transaction;
    }

    public void execute(UUID runId, RuleRow rule) {
        try {
            List<Map<String, String>> left = read(rule, rule.leftSourceId(), rule.leftTable(), leftColumns(rule.spec()));
            List<Map<String, String>> right = read(rule, rule.rightSourceId(), rule.rightTable(), rightColumns(rule.spec()));

            Result result = IntegrityComparator.compare(rule.spec(), left, right);

            transaction.executeWithoutResult(tx -> {
                Plan plan = DivergenceSync.plan(divergenceRepository.loadExisting(rule.id()), result.findings(),
                        result.truncated());
                divergenceRepository.apply(plan, rule, runId);
                int found = plan.inserts().size() + plan.refreshes().size() + plan.reappeared().size();
                runRepository.finishSuccess(runId, rule.id(), new RunStats(left.size(), right.size(),
                        result.analyzed(), result.valid(), result.skipped(), found, plan.inserts().size(),
                        plan.reappeared().size(), plan.cleared().size(), result.truncated()));
            });
        } catch (SourceReadException e) {
            // Erro "esperado" (tabela não existe, senha trocada...): a mensagem já é para o usuário.
            runRepository.finishFailure(runId, rule.id(), e.getMessage());
        } catch (RuntimeException e) {
            // Erro inesperado: detalhes técnicos vão para o LOG, não para a tela.
            log.error("Falha inesperada ao executar a regra de integridade {}", rule.id(), e);
            runRepository.finishFailure(runId, rule.id(),
                    "Erro interno ao executar a regra. A equipe da DevGuard foi avisada pelos logs.");
        }
    }

    private List<Map<String, String>> read(RuleRow rule, UUID sourceId, String table, List<String> columns) {
        SourceRow source = sourceRepository.find(rule.organizationId(), rule.projectId(), sourceId)
                .orElseThrow(() -> new SourceReadException("Fonte de dados não encontrada (foi removida?)."));
        return reader.read(source, table, columns);
    }

    /** A chave + os campos comparados de cada lado: só o que a regra usa. */
    static List<String> leftColumns(RuleSpec spec) {
        List<String> columns = new ArrayList<>();
        columns.add(spec.key().left());
        for (Comparison comparison : spec.comparisons()) {
            columns.add(comparison.left());
        }
        return columns;
    }

    static List<String> rightColumns(RuleSpec spec) {
        List<String> columns = new ArrayList<>();
        columns.add(spec.key().right());
        for (Comparison comparison : spec.comparisons()) {
            columns.add(comparison.right());
        }
        return columns;
    }
}
