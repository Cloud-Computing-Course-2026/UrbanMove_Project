package com.urbanmove.history.infrastructure.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Lee el contrato del módulo de Viajes, no una copia: si cambia de forma incompatible, estas pruebas fallan.
 * Ese contrato no trae ejemplos, así que los de aquí se validan contra él en RideEventReaderTest.
 */
final class RideContract {
    static final String STARTED = "RideStarted";
    static final String FINISHED = "RideFinished";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path SCHEMA = Path.of("../rentals/docs/events.schema.json");

    private RideContract() {
    }

    static JsonNode schema() {
        try {
            return JSON.readTree(Files.readString(SCHEMA));
        } catch (IOException missing) {
            throw new UncheckedIOException(missing);
        }
    }

    /** Lo que incumple el evento, o una lista vacía si es válido. */
    static List<String> violations(JsonNode event) {
        return JsonSchemaFactory.getInstance(VersionFlag.V202012)
                .getSchema(schema(), SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build())
                .validate(event).stream().map(Object::toString).toList();
    }

    static ObjectNode started(UUID userId, UUID rideId) {
        ObjectNode event = JSON.createObjectNode().put("eventId", UUID.randomUUID().toString())
                .put("timestamp", "2026-12-30T10:00:00.250Z").put("source", "rides").put("type", STARTED)
                .put("schemaVersion", 1).put("correlationId", "ride-test");
        event.putObject("data").put("id", rideId.toString()).put("userId", userId.toString())
                .put("vehicleId", "10000000-0000-0000-0000-000000000001").putNull("reservationId")
                .put("vehicleType", "BICYCLE").put("status", "IN_PROGRESS")
                .put("originZoneId", "00000000-0000-0000-0000-000000000001").putNull("destinationZoneId")
                .put("startedAt", "2026-12-30T10:00:00.123456Z").putNull("finishedAt")
                .putNull("durationSeconds").putNull("preliminaryCost").put("currency", "EUR")
                .put("unlockFee", 0.50).put("pricePerMinute", 0.10);
        return event;
    }

    /** El fin del mismo viaje: 61 segundos en bicicleta, 0,70 EUR. */
    static ObjectNode finished(UUID userId, UUID rideId) {
        ObjectNode event = started(userId, rideId).put("type", FINISHED).put("timestamp", "2026-12-30T10:01:01.250Z");
        event.withObject("/data").put("status", "FINISHED")
                .put("destinationZoneId", "00000000-0000-0000-0000-000000000002")
                .put("finishedAt", "2026-12-30T10:01:01.123456Z").put("durationSeconds", 61)
                .put("preliminaryCost", 0.70);
        return event;
    }
}
