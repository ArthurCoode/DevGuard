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
 * O mesmo valor chega escrito de jeitos diferentes ("1.050,00", "1050.00", "06/12/2026 10:00", ISO):
 * converte para BigDecimal e Instant antes de comparar.
 */
public final class ValueParsers {

    private ValueParsers() {
    }

    private static final Pattern NUMBER_CHARS = Pattern.compile("^-?[0-9.,]+$");

    /**
     * Separador decimal: com "." e ",", o que aparece por último é o decimal; só "," é decimal;
     * um "." é decimal, vários "." são milhar. Moeda, espaços e "%" são ignorados.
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

    private static final List<DateTimeFormatter> LOCAL_DATE_TIMES = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm[:ss][.SSSSSSSSS][.SSSSSS][.SSS]"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss][.SSSSSSSSS][.SSSSSS][.SSS]"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm[:ss]"));

    private static final List<DateTimeFormatter> LOCAL_DATES = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"));

    /** Fuso "+00" do PostgreSQL: o Java só entende "+00:00". */
    private static final Pattern SHORT_OFFSET = Pattern.compile("([+-]\\d{2})$");

    /** Datas sem fuso usam o fuso da regra (padrão: Brasília); com fuso ou "Z" valem como estão. Sem hora = meia-noite. */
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
        }
        try {
            return Optional.of(OffsetDateTime.parse(withOffset.replace(' ', 'T')).toInstant());
        } catch (DateTimeParseException ignored) {
        }
        for (DateTimeFormatter format : LOCAL_DATE_TIMES) {
            try {
                return Optional.of(LocalDateTime.parse(value, format).atZone(zone).toInstant());
            } catch (DateTimeParseException ignored) {
            }
        }
        for (DateTimeFormatter format : LOCAL_DATES) {
            try {
                return Optional.of(LocalDate.parse(value, format).atStartOfDay(zone).toInstant());
            } catch (DateTimeParseException ignored) {
            }
        }
        return Optional.empty();
    }

    public enum Transform {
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
