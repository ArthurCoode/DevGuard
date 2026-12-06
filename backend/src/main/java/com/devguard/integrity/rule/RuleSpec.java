package com.devguard.integrity.rule;

import com.devguard.integrity.rule.ValueParsers.Transform;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * A parte "lógica" de uma regra: o que comparar e como. É gravada como JSONB
 * (coluna config) e é exatamente o que o IntegrityComparator recebe.
 *
 * Separar isto das colunas "administrativas" (nome, frequência, fontes...)
 * deixa o comparador independente de banco: ele recebe um RuleSpec e linhas,
 * e devolve divergências.
 */
public record RuleSpec(KeyMapping key, Checks checks, List<Comparison> comparisons, String timeZone) {

    /** Como ligar um registro da fonte A ao da fonte B (spec 7.3: "campos de identificação"). */
    public record KeyMapping(String left, String right, Transform transform) {
    }

    /** Verificações que não dependem de um campo específico. */
    public record Checks(boolean missingInRight, boolean missingInLeft, boolean duplicates) {
    }

    public enum ComparisonType {
        /** Texto igual (depois da transformação). */
        TEXT,
        /** Número igual, com tolerância absoluta (ex.: 0.01 = um centavo). */
        NUMBER,
        /** Data/hora igual, com tolerância em minutos. */
        DATE,
        /** Status equivalentes segundo um mapa (ex.: "paid" no A = "PAGO" no B). */
        STATUS
    }

    /**
     * Um par de campos e a condição de comparação.
     *   tolerance          NUMBER: diferença máxima aceita (padrão 0)
     *   toleranceMinutes   DATE:   diferença máxima em minutos (padrão 0)
     *   statusMap          STATUS: valor no A -> valor esperado no B
     */
    public record Comparison(String left, String right, ComparisonType type, Transform transform,
                             BigDecimal tolerance, Integer toleranceMinutes, Map<String, String> statusMap) {
    }
}
