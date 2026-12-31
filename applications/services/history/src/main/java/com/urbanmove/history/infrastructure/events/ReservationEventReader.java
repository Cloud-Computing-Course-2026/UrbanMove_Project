package com.urbanmove.history.infrastructure.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Traduce los CloudEvents de Reservas a entradas del historial. El contrato es su AsyncAPI y su JSON Schema.
 * Solo valida lo que usa (tolerant reader): un campo nuevo, o uno que aquí no se lee, no rompe Historial.
 * Cualquier problema de formato es definitivo: lanza InvalidEventException y el mensaje acaba en la DLQ.
 */
@Component
class ReservationEventReader {
    /** Tipos que se consumen, con su versión. También son las claves de enrutamiento de la cola. */
    static final Map<String, ActivityType> ACTIVITIES = Map.of(
            "urbanmove.reservations.VehicleReserved.v1", ActivityType.VEHICLE_RESERVED,
            "urbanmove.reservations.ReservationCancelled.v1", ActivityType.RESERVATION_CANCELLED,
            "urbanmove.reservations.ReservationExpired.v1", ActivityType.RESERVATION_EXPIRED);
    private static final String SPEC_VERSION = "1.0";
    /** El id solo es único dentro de su source. Al exigir este, basta con el id para detectar repetidos. */
    private static final String SOURCE = "/urbanmove/reservations";
    /** Una 1.x solo añade campos opcionales. Una 2.x podría cambiar el significado de los que se leen. */
    private static final String SUPPORTED_SCHEMA = "urn:urbanmove:reservations:reservation:1.";

    private final ObjectMapper json;

    ReservationEventReader(ObjectMapper json) {
        this.json = json;
    }

    ReadEvent read(byte[] body) {
        JsonNode event = parse(body);
        String type = event.path("type").asText();
        ActivityType activity = ACTIVITIES.get(type);
        if (activity == null) {
            throw new InvalidEventException("type no soportado");
        }
        if (!SPEC_VERSION.equals(event.path("specversion").asText()) || !SOURCE.equals(event.path("source").asText())) {
            throw new InvalidEventException("No es un CloudEvent 1.0 de Reservas");
        }
        if (!event.path("dataschema").asText().startsWith(SUPPORTED_SCHEMA)) {
            throw new InvalidEventException("Versión del esquema no soportada");
        }
        JsonNode data = event.path("data");
        try {
            UserHistoryEntry entry = new UserHistoryEntry(
                    UUID.fromString(event.path("id").asText()),
                    UUID.fromString(data.path("userId").asText()),
                    activity,
                    UUID.fromString(data.path("reservationId").asText()).toString(),
                    Instant.parse(event.path("time").asText()));
            return new ReadEvent(type, entry, event.path("correlationid").asText(null));
        } catch (RuntimeException e) {
            throw new InvalidEventException("Campos de la reserva inválidos: " + e.getClass().getSimpleName());
        }
    }

    private JsonNode parse(byte[] body) {
        try {
            return json.readTree(body);
        } catch (IOException e) {
            throw new InvalidEventException("El mensaje no es JSON válido");
        }
    }
}
