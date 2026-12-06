package com.devguard.integrity.rule;

import com.devguard.integrity.rule.RuleSpec.Comparison;
import com.devguard.integrity.rule.RuleSpec.ComparisonType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Compara duas listas de registros segundo uma regra e devolve as
 * divergências (spec 7.6). É o "cérebro" da Data Integrity.
 *
 * ALGORITMO: hash join em memória.
 *  1. indexa o lado B por chave (HashMap: chave -> registros);
 *  2. percorre o lado A e, para cada chave, busca no índice em O(1).
 * Total O(n + m). A alternativa ingênua — para cada registro de A, procurar
 * em todo o B — seria O(n × m): com 50 mil linhas de cada lado, 2,5 BILHÕES
 * de comparações em vez de 100 mil.
 *
 * Classe pura: recebe linhas (mapas coluna -> texto), devolve achados.
 * Quem busca os dados no banco ou no CSV é o motor de execução (etapa 2.3).
 */
public final class IntegrityComparator {

    /** Proteção: uma regra mal configurada não pode gerar um milhão de divergências. */
    public static final int MAX_FINDINGS = 10_000;

    public enum FindingType {
        /** Existe em A, não em B (ou vice-versa). */
        MISSING_IN_RIGHT,
        MISSING_IN_LEFT,
        /** Mesma chave mais de uma vez na mesma fonte. */
        DUPLICATE,
        /** Valores diferentes (TEXT e NUMBER). */
        VALUE_MISMATCH,
        /** Status sem equivalência. */
        STATUS_MISMATCH,
        /** Datas fora da tolerância. */
        TIME_MISMATCH
    }

    public enum Side { LEFT, RIGHT }

    /**
     * Uma divergência. field/leftValue/rightValue são nulos quando não se
     * aplicam (ex.: registro ausente não tem "campo").
     */
    public record Finding(FindingType type, String key, String field, String leftValue, String rightValue,
                          String message) {
    }

    /**
     * analyzed: chaves distintas analisadas (A ∪ B)
     * valid:    chaves sem nenhuma divergência
     * skipped:  linhas ignoradas por chave vazia
     */
    public record Result(int analyzed, int valid, int skipped, List<Finding> findings, boolean truncated) {
    }

    private IntegrityComparator() {
    }

    public static Result compare(RuleSpec spec, List<Map<String, String>> left, List<Map<String, String>> right) {
        ZoneId zone = ZoneId.of(spec.timeZone() == null ? "America/Sao_Paulo" : spec.timeZone());
        Collector collector = new Collector();
        int[] skipped = {0};

        Map<String, List<Map<String, String>>> leftByKey = index(left, spec.key().left(), spec, skipped);
        Map<String, List<Map<String, String>>> rightByKey = index(right, spec.key().right(), spec, skipped);

        if (spec.checks().duplicates()) {
            reportDuplicates(leftByKey, Side.LEFT, collector);
            reportDuplicates(rightByKey, Side.RIGHT, collector);
        }

        for (Map.Entry<String, List<Map<String, String>>> entry : leftByKey.entrySet()) {
            String key = entry.getKey();
            List<Map<String, String>> matches = rightByKey.get(key);
            if (matches == null) {
                if (spec.checks().missingInRight()) {
                    collector.add(new Finding(FindingType.MISSING_IN_RIGHT, key, null, null, null,
                            "Registro " + key + " existe na fonte A e não foi encontrado na fonte B."));
                }
                continue;
            }
            // Com duplicidade, comparamos o PRIMEIRO de cada lado (a duplicidade já virou achado próprio).
            Map<String, String> a = entry.getValue().getFirst();
            Map<String, String> b = matches.getFirst();
            for (Comparison comparison : spec.comparisons()) {
                compareField(key, comparison, a, b, zone).ifPresent(collector::add);
            }
        }

        if (spec.checks().missingInLeft()) {
            for (String key : rightByKey.keySet()) {
                if (!leftByKey.containsKey(key)) {
                    collector.add(new Finding(FindingType.MISSING_IN_LEFT, key, null, null, null,
                            "Registro " + key + " existe na fonte B e não foi encontrado na fonte A."));
                }
            }
        }

        // "Analisados" = chaves distintas dos dois lados; "válidos" = as que não tiveram achado.
        Set<String> allKeys = new HashSet<>(leftByKey.keySet());
        allKeys.addAll(rightByKey.keySet());
        int valid = (int) allKeys.stream().filter(key -> !collector.keysWithFindings.contains(key)).count();

        return new Result(allKeys.size(), valid, skipped[0], List.copyOf(collector.findings), collector.truncated);
    }

    private static Map<String, List<Map<String, String>>> index(List<Map<String, String>> rows, String keyField,
                                                                RuleSpec spec, int[] skipped) {
        // LinkedHashMap: mantém a ordem original, então os achados saem numa ordem previsível.
        Map<String, List<Map<String, String>>> byKey = new LinkedHashMap<>();
        for (Map<String, String> row : rows) {
            String key = ValueParsers.apply(spec.key().transform(), row.get(keyField));
            if (key.isEmpty()) {
                skipped[0]++;
                continue;
            }
            byKey.computeIfAbsent(key, k -> new ArrayList<>(1)).add(row);
        }
        return byKey;
    }

    private static void reportDuplicates(Map<String, List<Map<String, String>>> byKey, Side side, Collector collector) {
        String name = side == Side.LEFT ? "A" : "B";
        byKey.forEach((key, rows) -> {
            if (rows.size() > 1) {
                // field = a fonte: duplicado em A e em B são DOIS problemas distintos
                // (e precisam de "impressões digitais" diferentes).
                collector.add(new Finding(FindingType.DUPLICATE, key, "fonte " + name, String.valueOf(rows.size()), null,
                        "Identificador " + key + " aparece " + rows.size() + " vezes na fonte " + name + "."));
            }
        });
    }

    static Optional<Finding> compareField(String key, Comparison comparison, Map<String, String> a,
                                          Map<String, String> b, ZoneId zone) {
        String rawA = a.get(comparison.left());
        String rawB = b.get(comparison.right());
        String valueA = ValueParsers.apply(comparison.transform(), rawA);
        String valueB = ValueParsers.apply(comparison.transform(), rawB);
        String field = comparison.left() + " ↔ " + comparison.right();

        // Os dois vazios = equivalentes. Só um vazio = divergência (qualquer tipo).
        if (valueA.isEmpty() && valueB.isEmpty()) {
            return Optional.empty();
        }
        FindingType mismatchType = switch (comparison.type()) {
            case STATUS -> FindingType.STATUS_MISMATCH;
            case DATE -> FindingType.TIME_MISMATCH;
            case TEXT, NUMBER -> FindingType.VALUE_MISMATCH;
        };
        if (valueA.isEmpty() || valueB.isEmpty()) {
            return Optional.of(new Finding(mismatchType, key, field, rawA, rawB,
                    "Campo " + field + " vazio em uma das fontes."));
        }

        return switch (comparison.type()) {
            case TEXT -> valueA.equals(valueB)
                    ? Optional.empty()
                    : Optional.of(new Finding(mismatchType, key, field, rawA, rawB,
                    "Valores diferentes em " + field + "."));
            case NUMBER -> compareNumbers(key, field, comparison, rawA, rawB);
            case DATE -> compareDates(key, field, comparison, rawA, rawB, zone);
            case STATUS -> compareStatus(key, field, comparison, valueA, valueB, rawA, rawB);
        };
    }

    private static Optional<Finding> compareNumbers(String key, String field, Comparison comparison,
                                                    String rawA, String rawB) {
        Optional<BigDecimal> a = ValueParsers.number(rawA);
        Optional<BigDecimal> b = ValueParsers.number(rawB);
        if (a.isEmpty() || b.isEmpty()) {
            return Optional.of(new Finding(FindingType.VALUE_MISMATCH, key, field, rawA, rawB,
                    "Valor não numérico em " + field + "."));
        }
        BigDecimal tolerance = comparison.tolerance() == null ? BigDecimal.ZERO : comparison.tolerance();
        BigDecimal difference = a.get().subtract(b.get()).abs();
        if (difference.compareTo(tolerance) <= 0) {
            return Optional.empty();
        }
        return Optional.of(new Finding(FindingType.VALUE_MISMATCH, key, field, rawA, rawB,
                "Diferença de " + difference.stripTrailingZeros().toPlainString() + " em " + field
                        + " (tolerância " + tolerance.stripTrailingZeros().toPlainString() + ")."));
    }

    private static Optional<Finding> compareDates(String key, String field, Comparison comparison,
                                                  String rawA, String rawB, ZoneId zone) {
        Optional<Instant> a = ValueParsers.instant(rawA, zone);
        Optional<Instant> b = ValueParsers.instant(rawB, zone);
        if (a.isEmpty() || b.isEmpty()) {
            return Optional.of(new Finding(FindingType.TIME_MISMATCH, key, field, rawA, rawB,
                    "Data em formato não reconhecido em " + field + "."));
        }
        long toleranceMinutes = comparison.toleranceMinutes() == null ? 0 : comparison.toleranceMinutes();
        Duration difference = Duration.between(a.get(), b.get()).abs();
        if (difference.compareTo(Duration.ofMinutes(toleranceMinutes)) <= 0) {
            return Optional.empty();
        }
        return Optional.of(new Finding(FindingType.TIME_MISMATCH, key, field, rawA, rawB,
                "Diferença de " + describe(difference) + " em " + field + " (tolerância "
                        + toleranceMinutes + " min)."));
    }

    /**
     * O mapa diz "o valor X no A equivale ao valor Y no B". Comparação sem
     * diferenciar maiúsculas: "Pago" e "PAGO" são o mesmo status.
     */
    private static Optional<Finding> compareStatus(String key, String field, Comparison comparison,
                                                   String valueA, String valueB, String rawA, String rawB) {
        Map<String, String> map = new HashMap<>();
        if (comparison.statusMap() != null) {
            comparison.statusMap().forEach((from, to) ->
                    map.put(from.trim().toLowerCase(Locale.ROOT), to.trim().toLowerCase(Locale.ROOT)));
        }
        String expected = map.get(valueA.toLowerCase(Locale.ROOT));
        if (expected == null) {
            // Sem mapa para esse valor: exige igualdade direta (útil quando os dois sistemas usam o mesmo texto).
            expected = valueA.toLowerCase(Locale.ROOT);
        }
        if (expected.equals(valueB.toLowerCase(Locale.ROOT))) {
            return Optional.empty();
        }
        return Optional.of(new Finding(FindingType.STATUS_MISMATCH, key, field, rawA, rawB,
                "Status '" + rawA.trim() + "' na fonte A deveria corresponder a '" + expected + "' na fonte B, mas está '"
                        + rawB.trim() + "'."));
    }

    private static String describe(Duration duration) {
        long minutes = duration.toMinutes();
        if (minutes < 1) return duration.toSeconds() + " s";
        if (minutes < 120) return minutes + " min";
        if (minutes < 48 * 60) return (minutes / 60) + " h";
        return (minutes / (60 * 24)) + " dias";
    }

    /** Junta os achados respeitando o limite e lembra quais chaves tiveram problema. */
    private static final class Collector {
        final List<Finding> findings = new ArrayList<>();
        final Set<String> keysWithFindings = new HashSet<>();
        boolean truncated;

        void add(Finding finding) {
            keysWithFindings.add(finding.key());
            if (findings.size() < MAX_FINDINGS) {
                findings.add(finding);
            } else {
                truncated = true;
            }
        }
    }
}
