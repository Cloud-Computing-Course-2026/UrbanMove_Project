package com.urbanmove.history.infrastructure.events;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Sobres UserRegistered con el mismo formato que publica Identidad (camelCase, sin email). */
final class TestEvents {
    static final String REGISTERED_AT = "2026-12-09T10:00:00Z";

    private TestEvents() {
    }

    static byte[] userRegistered(UUID eventId, UUID userId, String correlationId) {
        return ("""
                {"eventId":"%s","timestamp":"2026-12-09T10:00:01Z","source":"identity","type":"UserRegistered",
                 "schemaVersion":1,"correlationId":"%s",
                 "data":{"userId":"%s","role":"USER","registeredAt":"%s"}}
                """).formatted(eventId, correlationId, userId, REGISTERED_AT).getBytes(StandardCharsets.UTF_8);
    }
}
