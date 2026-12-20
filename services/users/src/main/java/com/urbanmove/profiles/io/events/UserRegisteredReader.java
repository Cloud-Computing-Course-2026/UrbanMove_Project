package com.urbanmove.profiles.io.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.profiles.model.InvalidEventException;
import com.urbanmove.profiles.model.Role;
import com.urbanmove.profiles.model.UserRegisteredEvent;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Lee el sobre común de eventos (camelCase, como identity y rides):
 * eventId, timestamp, source, type, schemaVersion, correlationId, data{userId, role, registeredAt}.
 * Cualquier problema de formato es definitivo: lanza InvalidEventException (el mensaje acaba en la DLQ).
 */
@Component
public class UserRegisteredReader {
    public static final String TYPE = UserRegisteredEvent.TYPE;
    static final int SUPPORTED_SCHEMA_VERSION = 1;

    private final ObjectMapper json;

    public UserRegisteredReader(ObjectMapper json) {
        this.json = json;
    }

    public UserRegisteredEvent read(byte[] body) {
        JsonNode envelope = parse(body);
        requireText(envelope, "type", TYPE);
        if (envelope.path("schemaVersion").asInt(-1) != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidEventException("schemaVersion no soportada");
        }
        JsonNode data = envelope.path("data");
        try {
            return new UserRegisteredEvent(
                    UUID.fromString(envelope.path("eventId").asText()),
                    envelope.path("correlationId").asText(null),
                    UUID.fromString(data.path("userId").asText()),
                    Role.valueOf(data.path("role").asText()),
                    Instant.parse(data.path("registeredAt").asText()));
        } catch (RuntimeException e) {
            throw new InvalidEventException("Campos de UserRegistered inválidos: " + e.getClass().getSimpleName());
        }
    }

    private JsonNode parse(byte[] body) {
        try {
            return json.readTree(body);
        } catch (IOException e) {
            throw new InvalidEventException("El mensaje no es JSON válido");
        }
    }

    private static void requireText(JsonNode envelope, String field, String expected) {
        if (!expected.equals(envelope.path(field).asText())) {
            throw new InvalidEventException("Se esperaba " + field + "=" + expected);
        }
    }
}
