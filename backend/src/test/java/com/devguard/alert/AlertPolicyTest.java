package com.devguard.alert;

import com.devguard.alert.AlertPolicy.Decision;
import com.devguard.alert.AlertPolicy.Type;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertPolicyTest {

    @Test
    void limiarEhInclusivo() {
        assertFalse(AlertPolicy.isFiring(Type.FAILURE_SPIKE, 4, 5));
        assertTrue(AlertPolicy.isFiring(Type.FAILURE_SPIKE, 5, 5));
        assertTrue(AlertPolicy.isFiring(Type.REJECTED_EVENTS, 9, 5));
        assertTrue(AlertPolicy.isFiring(Type.OPERATIONS_STALLED, 1, 1));
    }

    @Test
    void semEventosDisparaSoComZeroIgnorandoOLimiar() {
        assertTrue(AlertPolicy.isFiring(Type.NO_EVENTS, 0, 1));
        assertFalse(AlertPolicy.isFiring(Type.NO_EVENTS, 1, 1));
        assertFalse(AlertPolicy.isFiring(Type.NO_EVENTS, 3, 100));
    }

    @Test
    void soAsTransicoesGeramNotificacao() {
        assertEquals(Decision.OPEN, AlertPolicy.decide(true, false));
        assertEquals(Decision.KEEP_OPEN, AlertPolicy.decide(true, true));
        assertEquals(Decision.RESOLVE, AlertPolicy.decide(false, true));
        assertEquals(Decision.NONE, AlertPolicy.decide(false, false));
    }

    @Test
    void tituloUsaSingularEPlural() {
        assertEquals("1 operação parada em Loja nos últimos 15 minutos",
                AlertPolicy.title(Type.OPERATIONS_STALLED, 1, 15, "Loja"));
        assertEquals("7 eventos com falha em Loja no último minuto",
                AlertPolicy.title(Type.FAILURE_SPIKE, 7, 1, "Loja"));
        assertEquals("Nenhum evento recebido em Loja nos últimos 30 minutos",
                AlertPolicy.title(Type.NO_EVENTS, 0, 30, "Loja"));
    }
}
