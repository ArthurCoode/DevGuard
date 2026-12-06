package com.devguard.integrity.divergence;

import com.devguard.integrity.run.DivergenceSync.Status;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DivergenceWorkflowTest {

    @Test
    void investigarNaoExigeJustificativa() {
        assertNull(DivergenceWorkflow.validate(Status.NEW, Status.INVESTIGATING, "  "));
    }

    @Test
    void resolverEIgnorarExigemJustificativa() {
        assertThrows(BadRequestException.class, () -> DivergenceWorkflow.validate(Status.NEW, Status.RESOLVED, null));
        assertThrows(BadRequestException.class, () -> DivergenceWorkflow.validate(Status.NEW, Status.IGNORED, "ok"));
        assertEquals("Pedido reenviado ao ERP",
                DivergenceWorkflow.validate(Status.INVESTIGATING, Status.RESOLVED, "  Pedido reenviado ao ERP  "));
    }

    @Test
    void mesmoStatusERecusado() {
        BadRequestException e = assertThrows(BadRequestException.class,
                () -> DivergenceWorkflow.validate(Status.NEW, Status.NEW, null));
        assertTrue(e.getMessage().contains("já está"));
    }

    /** Reabrir é permitido (e não exige justificativa: o histórico já mostra quem reabriu). */
    @Test
    void reabrirUmaResolvida() {
        assertNull(DivergenceWorkflow.validate(Status.RESOLVED, Status.INVESTIGATING, null));
    }

    @Test
    void cursorIdaEVolta() {
        DivergenceCursor cursor = new DivergenceCursor(Instant.parse("2026-12-06T21:00:00.123456Z"), UUID.randomUUID());
        assertEquals(cursor, DivergenceCursor.decode(cursor.encode()).orElseThrow());
        assertTrue(DivergenceCursor.decode("lixo!!").isEmpty());
    }
}
