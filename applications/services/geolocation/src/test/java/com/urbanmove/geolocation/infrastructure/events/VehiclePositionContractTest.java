package com.urbanmove.geolocation.infrastructure.events;

import static com.urbanmove.geolocation.infrastructure.events.VehiclePositionContract.ASYNC_API;
import static com.urbanmove.geolocation.infrastructure.events.VehiclePositionContract.MESSAGE;
import static com.urbanmove.geolocation.infrastructure.events.VehiclePositionContract.SCHEMA;
import static com.urbanmove.geolocation.infrastructure.events.VehiclePositionContract.violations;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

/** El contrato es coherente por sí mismo (ADR-13). VehiclePositionReaderTest lo compara con lo que lee el servicio. */
class VehiclePositionContractTest {
    @Test
    void theChannelTheMessageAndTheSchemaAgree() {
        String type = SCHEMA.at("/properties/type/const").asText();

        assertThat(ASYNC_API.path("asyncapi").asText()).isEqualTo("2.6.0");
        assertThat(ASYNC_API.path("channels").fieldNames()).toIterable().containsExactly(type);
        assertThat(ASYNC_API.path("channels").path(type).at("/subscribe/message/$ref").asText())
                .isEqualTo("#/components/messages/VehiclePositionReported");
        assertThat(MESSAGE.at("/payload/$ref").asText()).isEqualTo("./vehicle-position.v1.schema.json");
        assertThat(SCHEMA.path("$id").asText())
                .isEqualTo("urn:urbanmove:telemetry:vehicle-position:" + ASYNC_API.at("/info/version").asText());
    }

    @Test
    void validExamplesMatchTheSchemaAndARetryIsIdentical() {
        JsonNode examples = MESSAGE.path("examples");
        assertThat(examples).hasSize(3);
        for (JsonNode example : examples) {
            JsonNode event = example.path("payload");
            assertThat(violations(event)).as(example.path("name").asText()).isEmpty();
            // Un JSON Schema no puede comparar dos campos entre sí.
            assertThat(event.path("subject")).isEqualTo(event.at("/data/vehicleId"));
        }
        assertThat(examples.at("/1/payload")).isEqualTo(examples.at("/0/payload"));
    }

    @Test
    void invalidExamplesBreakTheSchema() {
        assertThat(MESSAGE.path("x-invalid-examples")).hasSize(6).allSatisfy(example ->
                assertThat(violations(example.path("payload"))).as(example.path("name").asText()).hasSize(1));
    }
}
