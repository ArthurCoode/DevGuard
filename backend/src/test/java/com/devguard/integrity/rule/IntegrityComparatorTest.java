package com.devguard.integrity.rule;

import com.devguard.integrity.rule.IntegrityComparator.Finding;
import com.devguard.integrity.rule.IntegrityComparator.FindingType;
import com.devguard.integrity.rule.IntegrityComparator.Result;
import com.devguard.integrity.rule.RuleSpec.Checks;
import com.devguard.integrity.rule.RuleSpec.Comparison;
import com.devguard.integrity.rule.RuleSpec.ComparisonType;
import com.devguard.integrity.rule.RuleSpec.KeyMapping;
import com.devguard.integrity.rule.ValueParsers.Transform;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * O cenário da spec 7.3: pedidos no checkout (fonte A, banco) x ERP (fonte B, planilha).
 *   order_id ↔ pedido_id · total_amount ↔ valor_total · payment_status ↔ status_pagamento
 */
class IntegrityComparatorTest {

    private static final Comparison VALOR = new Comparison("total_amount", "valor_total", ComparisonType.NUMBER,
            null, new BigDecimal("0.01"), null, null);
    private static final Comparison STATUS = new Comparison("payment_status", "status_pagamento",
            ComparisonType.STATUS, null, null, null, Map.of("paid", "PAGO", "pending", "PENDENTE"));
    private static final Comparison PAGO_EM = new Comparison("paid_at", "data_pagamento", ComparisonType.DATE,
            null, null, 60, null);

    private static RuleSpec spec(Checks checks, Comparison... comparisons) {
        return new RuleSpec(new KeyMapping("order_id", "pedido_id", Transform.NONE), checks, List.of(comparisons),
                "America/Sao_Paulo");
    }

    private static final Checks TUDO = new Checks(true, true, true);

    private static Map<String, String> pedido(String id, String total, String status, String paidAt) {
        return Map.of("order_id", id, "total_amount", total, "payment_status", status, "paid_at", paidAt);
    }

    private static Map<String, String> erp(String id, String valor, String status, String data) {
        return Map.of("pedido_id", id, "valor_total", valor, "status_pagamento", status, "data_pagamento", data);
    }

    @Test
    void tudoBatendoNaoGeraDivergencia() {
        Result result = IntegrityComparator.compare(spec(TUDO, VALOR, STATUS, PAGO_EM),
                List.of(pedido("1001", "199.90", "paid", "2026-12-06 13:00:00+00")),
                List.of(erp("1001", "199,90", "pago", "06/12/2026 10:30")));  // 30 min de diferença, tolerância 60

        assertEquals(List.of(), result.findings());
        assertEquals(1, result.analyzed());
        assertEquals(1, result.valid());
    }

    @Test
    void registroAusenteNosDoisSentidos() {
        Result result = IntegrityComparator.compare(spec(TUDO),
                List.of(pedido("1001", "1", "paid", ""), pedido("1002", "1", "paid", "")),
                List.of(erp("1001", "1", "PAGO", ""), erp("9999", "1", "PAGO", "")));

        assertEquals(List.of(FindingType.MISSING_IN_RIGHT, FindingType.MISSING_IN_LEFT), types(result));
        assertEquals("1002", result.findings().get(0).key());
        assertEquals("9999", result.findings().get(1).key());
        assertEquals(3, result.analyzed());
        assertEquals(1, result.valid());
    }

    @Test
    void checagensDesligadasNaoReportam() {
        Result result = IntegrityComparator.compare(spec(new Checks(false, false, false)),
                List.of(pedido("1", "1", "paid", ""), pedido("1", "1", "paid", "")),
                List.of(erp("2", "1", "PAGO", "")));
        assertEquals(List.of(), result.findings());
    }

    @Test
    void valorForaDaToleranciaDiverge() {
        Result result = IntegrityComparator.compare(spec(TUDO, VALOR),
                List.of(pedido("1001", "199.90", "paid", ""), pedido("1002", "50.00", "paid", "")),
                List.of(erp("1001", "199,89", "PAGO", ""), erp("1002", "R$ 45,00", "PAGO", "")));

        // 1 centavo está dentro da tolerância; 5 reais, não.
        assertEquals(1, result.findings().size());
        Finding finding = result.findings().getFirst();
        assertEquals(FindingType.VALUE_MISMATCH, finding.type());
        assertEquals("1002", finding.key());
        assertEquals("50.00", finding.leftValue());
        assertEquals("R$ 45,00", finding.rightValue());
        assertTrue(finding.message().contains("Diferença de 5"), finding.message());
    }

    @Test
    void statusSemEquivalencia() {
        Result result = IntegrityComparator.compare(spec(TUDO, STATUS),
                List.of(pedido("1", "1", "paid", ""), pedido("2", "1", "pending", ""), pedido("3", "1", "refunded", "")),
                List.of(erp("1", "1", "PAGO", ""), erp("2", "1", "PAGO", ""), erp("3", "1", "REFUNDED", "")));

        // 1: ok · 2: pending deveria ser PENDENTE · 3: sem mapa, mas texto igual (ignora maiúsculas) = ok
        assertEquals(1, result.findings().size());
        assertEquals(FindingType.STATUS_MISMATCH, result.findings().getFirst().type());
        assertEquals("2", result.findings().getFirst().key());
    }

    @Test
    void dataForaDaToleranciaEInconsistenciaTemporal() {
        Result result = IntegrityComparator.compare(spec(TUDO, PAGO_EM),
                List.of(pedido("1", "1", "paid", "2026-12-06T13:00:00Z")),
                List.of(erp("1", "1", "PAGO", "07/12/2026 10:00")));  // um dia depois

        assertEquals(FindingType.TIME_MISMATCH, result.findings().getFirst().type());
        assertTrue(result.findings().getFirst().message().contains("24 h"), result.findings().getFirst().message());
    }

    @Test
    void duplicidadeEmCadaLado() {
        Result result = IntegrityComparator.compare(spec(TUDO),
                List.of(pedido("1", "1", "paid", ""), pedido("1", "1", "paid", "")),
                List.of(erp("1", "1", "PAGO", ""), erp("1", "1", "PAGO", ""), erp("1", "1", "PAGO", "")));

        assertEquals(List.of(FindingType.DUPLICATE, FindingType.DUPLICATE), types(result));
        assertTrue(result.findings().get(1).message().contains("3 vezes na fonte B"));
    }

    @Test
    void transformacaoNaChaveLigaCpfComESemPontuacao() {
        RuleSpec cpf = new RuleSpec(new KeyMapping("cpf", "documento", Transform.DIGITS_ONLY), TUDO, List.of(), null);
        Result result = IntegrityComparator.compare(cpf,
                List.of(Map.of("cpf", "123.456.789-00")),
                List.of(Map.of("documento", "12345678900")));
        assertEquals(List.of(), result.findings());
    }

    @Test
    void campoVazioEmUmLadoSoDiverge() {
        Comparison email = new Comparison("email", "email", ComparisonType.TEXT, Transform.LOWERCASE, null, null, null);
        RuleSpec emailSpec = new RuleSpec(new KeyMapping("id", "id", null), TUDO, List.of(email), null);
        Result result = IntegrityComparator.compare(emailSpec,
                List.of(Map.of("id", "1", "email", "Ana@X.com"), Map.of("id", "2", "email", "a@x.com"), Map.of("id", "3", "email", "")),
                List.of(Map.of("id", "1", "email", "ana@x.com"), Map.of("id", "2", "email", ""), Map.of("id", "3", "email", " ")));

        assertEquals(1, result.findings().size()); // só o 2: um vazio e o outro não
        assertEquals("2", result.findings().getFirst().key());
    }

    @Test
    void numeroInvalidoViraDivergenciaComMensagem() {
        Result result = IntegrityComparator.compare(spec(TUDO, VALOR),
                List.of(pedido("1", "abc", "paid", "")), List.of(erp("1", "10", "PAGO", "")));
        assertTrue(result.findings().getFirst().message().contains("não numérico"));
    }

    @Test
    void chaveVaziaEIgnoradaEContada() {
        Result result = IntegrityComparator.compare(spec(TUDO),
                List.of(pedido(" ", "1", "paid", ""), pedido("1", "1", "paid", "")),
                List.of(erp("1", "1", "PAGO", "")));
        assertEquals(1, result.skipped());
        assertEquals(List.of(), result.findings());
    }

    @Test
    void limiteDeAchadosProtegeContraRegraMalConfigurada() {
        List<Map<String, String>> left = new ArrayList<>();
        for (int i = 0; i < IntegrityComparator.MAX_FINDINGS + 50; i++) {
            left.add(pedido(String.valueOf(i), "1", "paid", ""));
        }
        Result result = IntegrityComparator.compare(spec(TUDO), left, List.of());

        assertEquals(IntegrityComparator.MAX_FINDINGS, result.findings().size());
        assertTrue(result.truncated());
        assertEquals(0, result.valid()); // as contagens continuam corretas mesmo truncando a lista
    }

    private static List<FindingType> types(Result result) {
        return result.findings().stream().map(Finding::type).toList();
    }
}
