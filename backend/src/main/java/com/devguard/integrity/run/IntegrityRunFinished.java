package com.devguard.integrity.run;

import com.devguard.integrity.run.DivergenceSync.Severity;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Evento INTERNO: "uma execução de regra de integridade terminou".
 *
 * O motor de verificação não sabe que existem incidentes, e nem deveria:
 * ele só publica o fato. Quem se interessa (hoje, a correlação de
 * incidentes) escuta. Mesmo padrão do AlertStateChanged da Fase 1.
 *
 * Só conta o que é NOVIDADE (divergências novas ou que reapareceram). Uma
 * divergência que já existia e continua lá não é notícia: se fosse, cada
 * execução de hora em hora "reacenderia" o mesmo incidente.
 *
 * @param newFindings     divergências novas + reaparecidas nesta execução
 * @param maxSeverity     a mais grave entre elas (null se newFindings = 0)
 * @param findingTypes    tipos encontrados (ex.: MISSING_IN_RIGHT): o diagnóstico usa
 * @param error           preenchido quando a execução FALHOU (fonte fora do ar, tabela sumiu...)
 */
public record IntegrityRunFinished(
        UUID runId,
        UUID organizationId,
        UUID projectId,
        UUID ruleId,
        String ruleName,
        boolean succeeded,
        int newFindings,
        Severity maxSeverity,
        Set<String> findingTypes,
        String error,
        Instant at
) {
}
