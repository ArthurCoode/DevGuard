package com.devguard.integrity.run;

import com.devguard.integrity.run.IntegrityRunRepository.RunStatus;
import com.devguard.integrity.run.IntegrityRunRepository.Trigger;

import java.time.Instant;
import java.util.UUID;

public final class IntegrityRunDtos {

    private IntegrityRunDtos() {
    }

    /** Spec 7.5: início, fim, fontes consultadas, registros analisados, válidos, divergências e erros. */
    public record RunView(UUID id, UUID ruleId, Trigger trigger, RunStatus status, String leftSource,
                          String rightSource, Instant startedAt, Instant finishedAt, Long durationMs,
                          Integer leftRows, Integer rightRows, Integer analyzed, Integer valid, Integer skipped,
                          Integer divergences, Integer newDivergences, Integer reappeared, Integer cleared,
                          boolean truncated, String error) {
    }
}
