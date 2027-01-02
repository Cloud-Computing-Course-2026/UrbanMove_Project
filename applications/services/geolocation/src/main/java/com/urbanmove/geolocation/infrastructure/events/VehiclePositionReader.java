package com.urbanmove.geolocation.infrastructure.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.geolocation.domain.VehiclePosition;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Traduce el CloudEvent VehiclePositionReported a una posición. El contrato está en docs/vehicle-position.
 * Solo valida lo que usa (tolerant reader), como Historial: un campo nuevo no rompe Geolocalización.
 */
@Component
class VehiclePositionReader {
    /** También es la clave de enrutamiento. */
    static final String TYPE = "urbanmove.telemetry.VehiclePositionReported.v1";
    private static final String SPEC_VERSION = "1.0";
    private static final String SOURCE = "/urbanmove/telemetry";
    /** Una 1.x solo añade campos opcionales. Una 2.x podría cambiar el significado de los que se leen. */
    private static final String SUPPORTED_SCHEMA = "urn:urbanmove:telemetry:vehicle-position:1.";

    private final ObjectMapper json;

    VehiclePositionReader(ObjectMapper json) {
        this.json = json;
    }

    /** El identificador y la correlación solo sirven para los registros. */
    record ReadEvent(UUID id, String correlationId, VehiclePosition position) {
    }

    ReadEvent read(byte[] body) {
        JsonNode event = parse(body);
        if (!TYPE.equals(event.path("type").asText()) || !SPEC_VERSION.equals(event.path("specversion").asText())
                || !SOURCE.equals(event.path("source").asText())) {
            throw new InvalidEventException("No es un CloudEvent de posición de Telemetría");
        }
        if (!event.path("dataschema").asText().startsWith(SUPPORTED_SCHEMA)) {
            throw new InvalidEventException("Versión del esquema no soportada");
        }
        JsonNode data = event.path("data");
        try {
            return new ReadEvent(uuid(event.path("id")), uuid(event.path("correlationid")).toString(),
                    new VehiclePosition(uuid(data.path("vehicleId")), number(data.path("latitude")),
                            number(data.path("longitude")), Instant.parse(data.path("observedAt").asText())));
        } catch (RuntimeException e) {
            throw new InvalidEventException("Campos de la posición inválidos: " + e.getClass().getSimpleName());
        }
    }

    private JsonNode parse(byte[] body) {
        try {
            return json.readTree(body);
        } catch (IOException e) {
            throw new InvalidEventException("El mensaje no es JSON válido");
        }
    }

    /** UUID.fromString admite formas abreviadas, como "1-1-1-1-1", que serían otro vehículo. */
    private static UUID uuid(JsonNode value) {
        UUID id = UUID.fromString(value.asText());
        if (!id.toString().equals(value.asText())) {
            throw new IllegalArgumentException("UUID abreviado o en mayúsculas");
        }
        return id;
    }

    /** asDouble convertiría un texto o un campo ausente en 0. */
    private static double number(JsonNode value) {
        if (!value.isNumber()) {
            throw new IllegalArgumentException("Se esperaba un número");
        }
        return value.doubleValue();
    }
}
