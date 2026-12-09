package com.urbanmove.profiles;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Sobres UserRegistered con el mismo formato que publica Identidad (camelCase, sin email). */
public final class TestEvents {
    private TestEvents() {
    }

    public static byte[] userRegistered(UUID eventId, UUID userId, String correlationId) {
        return ("""
                {"eventId":"%s","timestamp":"2026-12-09T10:00:00Z","source":"identity","type":"UserRegistered",
                 "schemaVersion":1,"correlationId":"%s",
                 "data":{"userId":"%s","role":"USER","registeredAt":"2026-12-09T10:00:00Z"}}
                """).formatted(eventId, correlationId, userId).getBytes(StandardCharsets.UTF_8);
    }
}
