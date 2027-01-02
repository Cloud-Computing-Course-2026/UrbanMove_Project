package com.urbanmove.geolocation.infrastructure.events;

import static com.urbanmove.geolocation.infrastructure.events.VehiclePositionContract.JSON;
import static com.urbanmove.geolocation.infrastructure.events.VehiclePositionContract.MESSAGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanmove.geolocation.domain.VehiclePosition;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** El lector acepta y rechaza lo mismo que los ejemplos del contrato. */
class VehiclePositionReaderTest {
    private final VehiclePositionReader reader = new VehiclePositionReader(JSON);

    @Test
    void readsTheExamplesOfTheContract() {
        var read = reader.read(bytes(example()));
        assertThat(read.id()).hasToString("3d9f0a52-6c1b-4e7d-9a30-5b8e2f7c4d11");
        assertThat(read.correlationId()).isEqualTo("0b0e7a52-4f0e-4f57-8a55-2f4f1f0f6c01");
        assertThat(read.position()).isEqualTo(new VehiclePosition(
                UUID.fromString("274437c5-b252-4dcf-97d3-079ea0062439"), 28.14, -15.43,
                Instant.parse("2027-01-02T18:00:00Z")));
        MESSAGE.path("examples").forEach(example -> reader.read(bytes(example.path("payload"))));
    }

    @Test
    void rejectsTheInvalidExamplesOfTheContract() {
        for (JsonNode example : MESSAGE.path("x-invalid-examples")) {
            assertInvalid(bytes(example.path("payload")), example.path("name").asText());
        }
    }

    @Test
    void ignoresNewFieldsAndMinorVersions() {
        ObjectNode event = example().put("dataschema", "urn:urbanmove:telemetry:vehicle-position:1.1.0").put("extra", 1);
        event.withObject("/data").put("speed", 12.5);
        assertThat(reader.read(bytes(event)).position()).isEqualTo(reader.read(bytes(example())).position());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{mal", "null", "[]", "\"texto\"", "{}"})
    void rejectsWhatIsNotAnEvent(String body) {
        assertInvalid(body.getBytes(StandardCharsets.UTF_8), body);
    }

    @ParameterizedTest
    @CsvSource({"/id, 1-1-1-1-1", "/id, ''", "/correlationid, x", "/type, urbanmove.telemetry.VehiclePositionReported.v2",
            "/specversion, 0.3", "/data/vehicleId, 1-1-1-1-1", "/data/observedAt, ayer", "/data/longitude, ''"})
    void rejectsAWrongField(String pointer, String value) {
        ObjectNode event = example();
        int slash = pointer.lastIndexOf('/');
        ObjectNode parent = slash == 0 ? event : (ObjectNode) event.at(pointer.substring(0, slash));
        parent.put(pointer.substring(slash + 1), value);
        assertInvalid(bytes(event), pointer);
    }

    private void assertInvalid(byte[] body, String name) {
        assertThatThrownBy(() -> reader.read(body)).as(name).isInstanceOf(InvalidEventException.class);
    }

    private static ObjectNode example() {
        return MESSAGE.at("/examples/0/payload").deepCopy();
    }

    private static byte[] bytes(JsonNode event) {
        return event.toString().getBytes(StandardCharsets.UTF_8);
    }
}
