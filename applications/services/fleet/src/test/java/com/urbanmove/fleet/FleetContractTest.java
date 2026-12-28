package com.urbanmove.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

class FleetContractTest {
    private final ObjectMapper json = new ObjectMapper();

    private JsonNode document(String name) throws Exception {
        try (var stream = getClass().getResourceAsStream("/static/" + name)) {
            Object value = new Yaml().load(stream);
            return json.valueToTree(value);
        }
    }

    @Test
    void asyncApiMatchesSchemaAndRejectsPrivateFields() throws Exception {
        var channel = document("asyncapi.yaml").path("channels").path("{eventType}");
        var message = channel.at("/subscribe/message");
        assertThat(message.at("/payload/$ref").asText()).isEqualTo("./vehicle.v1.schema.json");
        var schema = document("vehicle.v1.schema.json");
        assertThat(channel.at("/parameters/eventType/schema/enum")).isEqualTo(schema.at("/properties/type/enum"));
        var example = message.at("/examples/0/payload");
        var validator = PilotConsumer.schema();
        assertThat(validator.validate(example)).isEmpty();
        ((ObjectNode) example.get("data")).put("actor", "private");
        assertThat(validator.validate(example)).isNotEmpty();
    }

    @Test
    void purchaseExampleMatchesItsOwnSchemaAndDoesNotWidenV1() throws Exception {
        var example = document("purchases.asyncapi.yaml")
                .at("/channels/urbanmove.fleet.VehiclePurchased.v2/subscribe/message/examples/0/payload");
        var validator = com.networknt.schema.JsonSchemaFactory.getInstance(com.networknt.schema.SpecVersion.VersionFlag.V7)
                .getSchema(getClass().getResourceAsStream("/static/purchase.v2.schema.json"));
        assertThat(validator.validate(example)).isEmpty();
        assertThat(PilotConsumer.schema().validate(example)).isNotEmpty();
        ((ObjectNode) example.get("data")).put("unitCostMinor", 1);
        assertThat(validator.validate(example)).isNotEmpty();
    }

    @Test
    void openApiResolvesInternalReferencesAndDocumentsHistory() throws Exception {
        var api = document("openapi.yaml");
        assertThat(api.path("paths").findValues("operationId")).hasSizeGreaterThanOrEqualTo(11).doesNotHaveDuplicates();
        assertThat(api.path("paths").properties().stream()
                .anyMatch(entry -> entry.getKey().endsWith("/{id}/history") && entry.getValue().has("get"))).isTrue();
        for (var ref : api.findValuesAsText("$ref")) {
            assertThat(ref).startsWith("#/");
            assertThat(api.at(ref.substring(1)).isMissingNode()).as(ref).isFalse();
        }
    }
}
