package com.urbanmove.geolocation.infrastructure.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.yaml.snakeyaml.Yaml;

/** Lee el contrato del evento, no una copia: las pruebas usan sus mismos ejemplos. */
final class VehiclePositionContract {
    static final ObjectMapper JSON = new ObjectMapper();
    private static final Path DIRECTORY = Path.of("docs/vehicle-position");
    static final JsonNode ASYNC_API = JSON.valueToTree(new Yaml().<Object>load(read("asyncapi.yaml")));
    static final JsonNode MESSAGE = ASYNC_API.at("/components/messages/VehiclePositionReported");
    static final JsonNode SCHEMA = schema();

    private VehiclePositionContract() {
    }

    static Set<ValidationMessage> violations(JsonNode event) {
        var config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
        return JsonSchemaFactory.getInstance(VersionFlag.V7).getSchema(SCHEMA, config).validate(event);
    }

    /** El primer ejemplo del contrato con otro identificador, vehículo, punto e instante. */
    static ObjectNode event(UUID vehicleId, double latitude, double longitude, Instant observedAt) {
        ObjectNode event = MESSAGE.at("/examples/0/payload").deepCopy();
        event.put("id", UUID.randomUUID().toString()).put("subject", vehicleId.toString());
        event.withObject("/data").put("vehicleId", vehicleId.toString()).put("latitude", latitude)
                .put("longitude", longitude).put("observedAt", observedAt.toString());
        return event;
    }

    private static JsonNode schema() {
        try {
            return JSON.readTree(read("vehicle-position.v1.schema.json"));
        } catch (IOException malformed) {
            throw new UncheckedIOException(malformed);
        }
    }

    private static String read(String file) {
        try {
            return Files.readString(DIRECTORY.resolve(file));
        } catch (IOException missing) {
            throw new UncheckedIOException(missing);
        }
    }
}
