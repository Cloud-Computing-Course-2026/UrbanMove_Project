package com.urbanmove.history.infrastructure.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Traduce el sobre actual de Identidad (camelCase, ADR-13) a una entrada del historial:
 * eventId, timestamp, source, type, schemaVersion, correlationId, data{userId, role, registeredAt}.
 * Solo valida lo que usa (tolerant reader): un campo o un rol nuevos en Identidad no rompen Historial.
 * Cualquier problema de formato es definitivo: lanza InvalidEventException y el mensaje acaba en la DLQ.
 */
@Component
public class UserRegisteredReader {
    public static final String TYPE = "UserRegistered";
    static final int SUPPORTED_SCHEMA_VERSION = 1;

    private final ObjectMapper json;

    public UserRegisteredReader(ObjectMapper json) {
        this.json = json;
    }

    public ReadEvent read(byte[] body) {
        JsonNode envelope = parse(body);
        if (!TYPE.equals(envelope.path("type").asText())) {
            throw new InvalidEventException("Se esperaba type=" + TYPE);
        }
        if (envelope.path("schemaVersion").asInt(-1) != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidEventException("schemaVersion no soportada");
        }
        JsonNode data = envelope.path("data");
        try {
            UserHistoryEntry entry = new UserHistoryEntry(
                    UUID.fromString(envelope.path("eventId").asText()),
                    UUID.fromString(data.path("userId").asText()),
                    ActivityType.ACCOUNT_CREATED,
                    null,
                    Instant.parse(data.path("registeredAt").asText()));
            return new ReadEvent(entry, envelope.path("correlationId").asText(null));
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

    /** La entrada que se guardará y el correlationId, que solo sirve para los logs. */
    public record ReadEvent(UserHistoryEntry entry, String correlationId) {
    }
}
