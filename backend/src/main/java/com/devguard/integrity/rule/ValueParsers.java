package com.devguard.integrity.rule;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Lê valores que chegam como TEXTO de fontes diferentes. O mesmo valor pode
 * aparecer de jeitos diferentes em cada sistema:
 *
 *   número:  "1050.00" (banco)   "1.050,00" (planilha BR)   "R$ 1.050,00"
 *   data:    "2026-12-06 13:00:00+00" (timestamptz do PostgreSQL)
 *            "2026-12-06T10:00:00Z" (ISO)   "06/12/2026 10:00" (planilha BR)
 *
 * Comparar como texto diria que são diferentes. Então convertemos para
 * BigDecimal (número exato, sem erro de arredondamento do double) e Instant
 * (um ponto absoluto no tempo) antes de comparar.
 *
 * Classe pura: só entrada e saída, testada sem banco.
 */
public final class ValueParsers {

    private ValueParsers() {
    }

    // ------------------------------------------------------------- números

    private static final Pattern NUMBER_CHARS = Pattern.compile("^-?[0-9.,]+$");

    /**
     * Regras para decidir qual é o separador decimal:
     *  - tem "." E ","  -> o que aparece POR ÚLTIMO é o decimal
     *                      ("1.050,00" -> BR; "1,050.00" -> EUA);
     *  - só ","         -> decimal (padrão brasileiro: "199,90");
     *  - só "."         -> um ponto = decimal ("1050.5", como o banco devolve);
     *                      vários pontos = milhar ("1.234.567").
     * Moeda, espaços e "%" são ignorados.
     */
    public static Optional<BigDecimal> number(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String value = raw.replace("R$", "").replace("US$", "").replace("$", "").replace("%", "")
                .replace(" ", "").replace(" ", "").trim();
        if (value.isEmpty() || !NUMBER_CHARS.matcher(value).matches()) {
            return Optional.empty();
        }
        int lastComma = value.lastIndexOf(',');
        int lastDot = value.lastIndexOf('.');
        String normalized;
        if (lastComma >= 0 && lastDot >= 0) {
            normalized = lastComma > lastDot
                    ? value.replace(".", "").replace(',', '.')
                    : value.replace(",", "");
        } else if (lastComma >= 0) {
            if (value.indexOf(',') != lastComma) {
                return Optional.empty(); // "1,2,3": não é número
            }
            normalized = value.replace(',', '.');
        } else if (lastDot >= 0 && value.indexOf('.') != lastDot) {
            normalized = value.replace(".", "");
        } else {
            normalized = value;
        }
        try {
            return Optional.of(new BigDecimal(normalized));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    // --------------------------------------------------------------- datas

    private static final List<DateTimeFormatter> LOCAL_DATE_TIMES = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm[:ss][.SSSSSSSSS][.SSSSSS][.SSS]"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss][.SSSSSSSSS][.SSSSSS][.SSS]"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm[:ss]"));

    private static final List<DateTimeFormatter> LOCAL_DATES = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"));

    /** Fuso "+00" do PostgreSQL: o Java só entende "+00:00". */
    private static final Pattern SHORT_OFFSET = Pattern.compile("([+-]\\d{2})$");

    /**
     * Datas SEM fuso ("06/12/2026 10:00") são interpretadas no fuso informado
     * (o da regra; padrão: horário de Brasília). Datas COM fuso ou "Z" valem
     * como estão. Data sem hora = meia-noite daquele dia.
     */
    public static Optional<Instant> instant(String raw, ZoneId zone) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String value = raw.trim();

        String withOffset = SHORT_OFFSET.matcher(value).find() && value.length() > 10
                ? SHORT_OFFSET.matcher(value).replaceFirst("$1:00")
                : value;
        try {
            return Optional.of(Instant.parse(withOffset.replace(' ', 'T')));
        } catch (DateTimeParseException ignored) {
            // segue para as próximas tentativas
        }
        try {
            return Optional.of(OffsetDateTime.parse(withOffset.replace(' ', 'T')).toInstant());
        } catch (DateTimeParseException ignored) {
            // segue
        }
        for (DateTimeFormatter format : LOCAL_DATE_TIMES) {
            try {
                return Optional.of(LocalDateTime.parse(value, format).atZone(zone).toInstant());
            } catch (DateTimeParseException ignored) {
                // tenta o próximo formato
            }
        }
        for (DateTimeFormatter format : LOCAL_DATES) {
            try {
                return Optional.of(LocalDate.parse(value, format).atStartOfDay(zone).toInstant());
            } catch (DateTimeParseException ignored) {
                // tenta o próximo formato
            }
        }
        return Optional.empty();
    }

    // -------------------------------------------------------- transformações

    /** Transformações aplicadas ANTES de comparar (spec 7.3: "campos de transformação"). */
    public enum Transform {
        /** Só remove espaços nas pontas (sempre aplicado). */
        NONE,
        LOWERCASE,
        UPPERCASE,
        /** "123.456.789-00" -> "12345678900": CPF, CNPJ, telefone, CEP. */
        DIGITS_ONLY
    }

    public static String apply(Transform transform, String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        return switch (transform == null ? Transform.NONE : transform) {
            case NONE -> value;
            case LOWERCASE -> value.toLowerCase(Locale.ROOT);
            case UPPERCASE -> value.toUpperCase(Locale.ROOT);
            case DIGITS_ONLY -> value.replaceAll("\\D", "");
        };
    }
}
