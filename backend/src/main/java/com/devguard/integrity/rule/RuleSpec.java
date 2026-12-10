package com.devguard.integrity.rule;

import com.devguard.integrity.rule.ValueParsers.Transform;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Gravada como JSONB e recebida tal qual pelo IntegrityComparator, que assim não depende de banco. */
public record RuleSpec(KeyMapping key, Checks checks, List<Comparison> comparisons, String timeZone) {

    public record KeyMapping(String left, String right, Transform transform) {
    }

    public record Checks(boolean missingInRight, boolean missingInLeft, boolean duplicates) {
    }

    public enum ComparisonType {
        TEXT,
        NUMBER,
        DATE,
        STATUS
    }

    /**
     * tolerance (NUMBER): diferença máxima, padrão 0
     * toleranceMinutes (DATE): diferença máxima em minutos, padrão 0
     * statusMap (STATUS): valor no A -> valor esperado no B
     */
    public record Comparison(String left, String right, ComparisonType type, Transform transform,
                             BigDecimal tolerance, Integer toleranceMinutes, Map<String, String> statusMap) {
    }
}
