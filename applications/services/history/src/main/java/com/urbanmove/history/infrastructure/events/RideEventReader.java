package com.urbanmove.history.infrastructure.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.RideDetails;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Traduce RideStarted y RideFinished a entradas del historial. Viajes conserva su sobre v1, que no es CloudEvents
 * (ADR-13): eventId, timestamp, source, type, schemaVersion, correlationId, data. El contrato es su events.schema.json.
 * Cada evento trae el viaje completo, así que el fin se puede guardar aunque el inicio no haya llegado.
 * Solo valida lo que usa (tolerant reader). Un problema de formato es definitivo y el mensaje acaba en la DLQ.
 */
@Component
class RideEventReader {
    private static final String STARTED = "RideStarted";
    private static final String FINISHED = "RideFinished";
    /** Tipos que se consumen. También son las claves de enrutamiento de la cola. */
    static final Map<String, ActivityType> ACTIVITIES = Map.of(
            STARTED, ActivityType.RIDE_STARTED,
            FINISHED, ActivityType.RIDE_FINISHED);
    static final String SOURCE = "rides";
    static final int SUPPORTED_SCHEMA_VERSION = 1;
    private static final int COST_DECIMALS = 2;

    private final ObjectMapper json;

    RideEventReader(ObjectMapper json) {
        this.json = json;
    }

    ReadEvent read(byte[] body) {
        JsonNode event = parse(body);
        String type = event.path("type").asText();
        ActivityType activity = ACTIVITIES.get(type);
        if (activity == null) {
            throw new InvalidEventException("type no soportado");
        }
        if (!SOURCE.equals(event.path("source").asText())
                || event.path("schemaVersion").asInt(-1) != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidEventException("source o schemaVersion no soportados");
        }
        JsonNode data = event.path("data");
        boolean finished = activity == ActivityType.RIDE_FINISHED;
        try {
            UserHistoryEntry entry = new UserHistoryEntry(
                    uuid(event, "eventId"),
                    uuid(data, "userId"),
                    activity,
                    uuid(data, "id").toString(),
                    Instant.parse(text(data, finished ? "finishedAt" : "startedAt")),
                    finished ? finishedRide(data) : startedRide(data));
            return new ReadEvent(type, entry, event.path("correlationId").asText(null));
        } catch (RuntimeException e) {
            throw new InvalidEventException("Campos del viaje inválidos: " + e.getClass().getSimpleName());
        }
    }

    private static RideDetails startedRide(JsonNode data) {
        return RideDetails.started(uuid(data, "vehicleId"), text(data, "vehicleType"),
                data.hasNonNull("reservationId") ? uuid(data, "reservationId") : null, uuid(data, "originZoneId"));
    }

    private static RideDetails finishedRide(JsonNode data) {
        JsonNode duration = data.path("durationSeconds");
        JsonNode cost = data.path("preliminaryCost");
        // Sin esta comprobación, Jackson leería como 0 un campo que falta.
        if (!duration.isIntegralNumber() || !cost.isNumber()) {
            throw new IllegalArgumentException("Faltan la duración o el coste");
        }
        // setScale sin redondeo: falla si el coste trae más de dos decimales, en vez de cambiarlo.
        BigDecimal preliminaryCost = cost.decimalValue().setScale(COST_DECIMALS);
        return startedRide(data).finished(uuid(data, "destinationZoneId"), duration.longValue(), preliminaryCost,
                text(data, "currency"));
    }

    private static UUID uuid(JsonNode node, String field) {
        return UUID.fromString(text(node, field));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException("Falta " + field);
        }
        return value.textValue();
    }

    private JsonNode parse(byte[] body) {
        try {
            return json.readTree(body);
        } catch (IOException e) {
            throw new InvalidEventException("El mensaje no es JSON válido");
        }
    }
}
