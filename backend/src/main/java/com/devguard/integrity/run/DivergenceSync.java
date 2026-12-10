package com.devguard.integrity.run;

import com.devguard.integrity.rule.IntegrityComparator.Finding;
import com.devguard.integrity.rule.IntegrityComparator.FindingType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Sumir NÃO resolve: resolver é decisão humana, com histórico. Resolvida que volta reabre como NEW
 * (a correção não pegou); ignorada só atualiza, sem barulho.
 */
public final class DivergenceSync {

    public enum Status { NEW, INVESTIGATING, ACKNOWLEDGED, RESOLVED, IGNORED }

    public enum Severity { LOW, MEDIUM, HIGH, CRITICAL }

    public record Existing(UUID id, Status status, boolean stillPresent) {
    }

    public record Insert(String fingerprint, Finding finding, Severity severity) {
    }

    public record Refresh(UUID id, Finding finding) {
    }

    public record Reappear(UUID id, Finding finding, boolean reopen, Status previousStatus) {
    }

    public record Plan(List<Insert> inserts, List<Refresh> refreshes, List<Reappear> reappeared, List<UUID> cleared) {
    }

    private DivergenceSync() {
    }

    /**
     * @param truncated a execução bateu no limite de achados: nada é marcado como "sumiu",
     * porque "não apareceu" pode só significar "não coube".
     */
    public static Plan plan(Map<String, Existing> existing, List<Finding> findings, boolean truncated) {
        List<Insert> inserts = new ArrayList<>();
        List<Refresh> refreshes = new ArrayList<>();
        List<Reappear> reappeared = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (Finding finding : findings) {
            String fingerprint = fingerprint(finding);
            if (!seen.add(fingerprint)) {
                continue; // achado repetido na mesma execução: conta uma vez
            }
            Existing current = existing.get(fingerprint);
            if (current == null) {
                inserts.add(new Insert(fingerprint, finding, severity(finding.type())));
            } else if (current.status() == Status.RESOLVED) {
                reappeared.add(new Reappear(current.id(), finding, true, current.status()));
            } else if (!current.stillPresent() && current.status() != Status.IGNORED) {
                reappeared.add(new Reappear(current.id(), finding, false, current.status()));
            } else {
                refreshes.add(new Refresh(current.id(), finding));
            }
        }

        List<UUID> cleared = new ArrayList<>();
        if (!truncated) {
            existing.forEach((fingerprint, current) -> {
                if (current.stillPresent() && !seen.contains(fingerprint)) {
                    cleared.add(current.id());
                }
            });
        }
        return new Plan(inserts, refreshes, reappeared, cleared);
    }

    /** O separador \u0000 evita colisões como ("ab", "c") x ("a", "bc"). */
    public static String fingerprint(Finding finding) {
        String raw = finding.type().name() + '\u0000' + finding.key() + '\u0000'
                + (finding.field() == null ? "" : finding.field());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }

    /** Registro ausente no destino e valor errado costumam ser dinheiro ou pedido perdido: HIGH. */
    public static Severity severity(FindingType type) {
        return switch (type) {
            case MISSING_IN_RIGHT, VALUE_MISMATCH, STATUS_MISMATCH -> Severity.HIGH;
            case MISSING_IN_LEFT, DUPLICATE, TIME_MISMATCH -> Severity.MEDIUM;
        };
    }
}
