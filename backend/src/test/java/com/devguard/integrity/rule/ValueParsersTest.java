package com.devguard.integrity.rule;

import com.devguard.integrity.rule.ValueParsers.Transform;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValueParsersTest {

    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    private static BigDecimal n(String raw) {
        return ValueParsers.number(raw).orElseThrow(() -> new AssertionError("não leu " + raw));
    }

    @Test
    void numerosEmFormatosDiferentesViramOMesmoValor() {
        BigDecimal esperado = new BigDecimal("1050.00");
        assertEquals(0, esperado.compareTo(n("1050.00")));      // banco
        assertEquals(0, esperado.compareTo(n("1.050,00")));     // planilha BR
        assertEquals(0, esperado.compareTo(n("1,050.00")));     // planilha EUA
        assertEquals(0, esperado.compareTo(n("R$ 1.050,00")));  // com moeda
        assertEquals(0, new BigDecimal("199.9").compareTo(n("199,90")));
        assertEquals(0, new BigDecimal("1234567").compareTo(n("1.234.567")));
        assertEquals(0, new BigDecimal("-3.5").compareTo(n("-3,5")));
    }

    @Test
    void textoQueNaoENumero() {
        assertEquals(Optional.empty(), ValueParsers.number("abc"));
        assertEquals(Optional.empty(), ValueParsers.number("1,2,3"));
        assertEquals(Optional.empty(), ValueParsers.number(""));
        assertEquals(Optional.empty(), ValueParsers.number(null));
    }

    @Test
    void datasEmFormatosDiferentesViramOMesmoInstante() {
        Instant esperado = Instant.parse("2026-12-06T13:00:00Z"); // 10:00 em Brasília (UTC-3)
        assertEquals(esperado, ValueParsers.instant("2026-12-06T13:00:00Z", SP).orElseThrow());
        assertEquals(esperado, ValueParsers.instant("2026-12-06 13:00:00+00", SP).orElseThrow()); // timestamptz do PG
        assertEquals(esperado, ValueParsers.instant("2026-12-06 13:00:00.000+00", SP).orElseThrow());
        assertEquals(esperado, ValueParsers.instant("2026-12-06T10:00:00-03:00", SP).orElseThrow());
        assertEquals(esperado, ValueParsers.instant("2026-12-06 10:00:00", SP).orElseThrow());     // sem fuso: Brasília
        assertEquals(esperado, ValueParsers.instant("06/12/2026 10:00", SP).orElseThrow());       // planilha BR
        assertEquals(Instant.parse("2026-12-06T03:00:00Z"), ValueParsers.instant("06/12/2026", SP).orElseThrow());
        assertEquals(Instant.parse("2026-12-06T03:00:00Z"), ValueParsers.instant("2026-12-06", SP).orElseThrow());
    }

    @Test
    void dataInvalida() {
        assertTrue(ValueParsers.instant("ontem", SP).isEmpty());
        assertTrue(ValueParsers.instant(" ", SP).isEmpty());
    }

    @Test
    void transformacoes() {
        assertEquals("12345678900", ValueParsers.apply(Transform.DIGITS_ONLY, " 123.456.789-00 "));
        assertEquals("ana@x.com", ValueParsers.apply(Transform.LOWERCASE, " Ana@X.com"));
        assertEquals("PAGO", ValueParsers.apply(Transform.UPPERCASE, "pago"));
        assertEquals("a b", ValueParsers.apply(Transform.NONE, "  a b  "));
        assertEquals("", ValueParsers.apply(null, null));
    }
}
