package com.devguard.event.query;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventCursorTest {

    @Test
    void codificaEDecodificaSemPerderPrecisao() {
        EventCursor original = new EventCursor(Instant.parse("2026-12-05T13:02:26.123456Z"), UUID.randomUUID());
        assertEquals(Optional.of(original), EventCursor.decode(original.encode()));
    }

    @Test
    void cursorAdulteradoViraVazioEmVezDeExcecao() {
        assertTrue(EventCursor.decode("isso-nao-eh-um-cursor").isEmpty());
        assertTrue(EventCursor.decode("").isEmpty());
        assertTrue(EventCursor.decode("%%%").isEmpty());
    }
}
