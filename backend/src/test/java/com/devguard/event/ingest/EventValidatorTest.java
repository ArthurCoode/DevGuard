package com.devguard.event.ingest;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventValidatorTest {

    private static final Instant NOW = Instant.parse("2026-12-05T13:00:00Z");
    private static final Set<String> ENVIRONMENTS = Set.of("development", "staging", "production");

    private static IngestEventRequest valid() {
        return new IngestEventRequest("evt-1", "payment.approved", "payment-service", "production",
                "order-1", NOW.minusSeconds(5), "success", null, Map.of("amount", 10), null);
    }

    private static List<String> validate(IngestEventRequest event) {
        return EventValidator.validate(event, ENVIRONMENTS, NOW);
    }

    @Test
    void eventoValidoNaoTemErros() {
        assertTrue(validate(valid()).isEmpty());
    }

    @Test
    void acumulaTodosOsErrosDeUmaVez() {
        IngestEventRequest event = new IngestEventRequest(null, null, null, null, null, null, null, null, null, null);
        List<String> errors = validate(event);
        // eventId, source, name, environment, occurredAt
        assertEquals(5, errors.size(), errors.toString());
    }

    @Test
    void ambienteDesconhecidoListaOsAmbientesValidos() {
        IngestEventRequest event = new IngestEventRequest("evt-1", "order.created", "shop", "prod",
                null, NOW, null, null, null, null);
        List<String> errors = validate(event);
        assertEquals(1, errors.size());
        assertTrue(errors.getFirst().contains("production"), errors.getFirst());
    }

    @Test
    void nomeComEspacoOuAcentoEhRejeitado() {
        IngestEventRequest event = new IngestEventRequest("evt-1", "pedido criado", "shop", "production",
                null, NOW, null, null, null, null);
        assertEquals(1, validate(event).size());
    }

    @Test
    void toleraPequenaDiferencaDeRelogioMasNaoGrande() {
        IngestEventRequest quaseAgora = new IngestEventRequest("evt-1", "a.b", "s", "production",
                null, NOW.plus(Duration.ofMinutes(4)), null, null, null, null);
        IngestEventRequest muitoNoFuturo = new IngestEventRequest("evt-1", "a.b", "s", "production",
                null, NOW.plus(Duration.ofMinutes(6)), null, null, null, null);

        assertTrue(validate(quaseAgora).isEmpty());
        assertEquals(1, validate(muitoNoFuturo).size());
    }

    @Test
    void statusAceitaSuccessEFailureEmQualquerCaixa() {
        for (String status : List.of("success", "FAILURE", "Success")) {
            IngestEventRequest event = new IngestEventRequest("evt-1", "a.b", "s", "production",
                    null, NOW, status, null, null, null);
            assertTrue(validate(event).isEmpty(), status);
        }
        IngestEventRequest invalido = new IngestEventRequest("evt-1", "a.b", "s", "production",
                null, NOW, "ok", null, null, null);
        assertEquals(1, validate(invalido).size());
    }

    @Test
    void camposLongosDemaisSaoRejeitados() {
        IngestEventRequest event = new IngestEventRequest("x".repeat(201), "a.b", "s", "production",
                "c".repeat(201), NOW, null, "e".repeat(4001), null, null);
        assertEquals(3, validate(event).size());
    }
}
