package com.urbanmove.reservations;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** Comprueba los contratos de Reservas: referencias, ejemplos válidos e inválidos y lo que esperan sus clientes (ADR-13). */
class ReservationsContractTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final JsonNode API = document("/static/openapi.yaml");
    private static final JsonNode CHANNEL = document("/static/asyncapi.yaml").path("channels").path("{eventType}");
    private static final JsonNode EVENT_SCHEMA = document("/static/reservation.v1.schema.json");

    @Test
    void everyEventTypeHasAValidExample() {
        JsonSchema schema = schema(EVENT_SCHEMA, VersionFlag.V7);
        List<String> documentedTypes = new ArrayList<>();
        for (JsonNode example : eventExamples()) {
            JsonNode event = example.path("payload");
            assertThat(schema.validate(event)).as(example.path("name").asText()).isEmpty();
            // Un JSON Schema no puede comparar dos campos entre sí.
            assertThat(event.path("subject")).isEqualTo(event.at("/data/reservationId"));
            documentedTypes.add(event.path("type").asText());
        }
        assertThat(CHANNEL.at("/parameters/eventType/schema/enum")).isEqualTo(EVENT_SCHEMA.at("/properties/type/enum"));
        assertThat(JSON.<JsonNode>valueToTree(documentedTypes)).isEqualTo(EVENT_SCHEMA.at("/properties/type/enum"));
    }

    @Test
    void invalidEventsAreRejected() {
        JsonSchema schema = schema(EVENT_SCHEMA, VersionFlag.V7);
        for (JsonNode invalid : document("/contracts/invalid-events.json")) {
            JsonNode event = eventExamples().get(0).path("payload").deepCopy();
            assertThat(schema.validate(event)).isEmpty();
            alter(event, invalid);
            assertThat(schema.validate(event)).as(invalid.path("case").asText()).isNotEmpty();
        }
    }

    @Test
    void aNewOptionalFieldDoesNotBreakConsumers() {
        ObjectNode event = eventExamples().get(0).path("payload").deepCopy();
        ((ObjectNode) event.path("data")).put("futureField", "value");
        assertThat(schema(EVENT_SCHEMA, VersionFlag.V7).validate(event)).isEmpty();
    }

    @Test
    void openApiReferencesExistAndOperationsAreUnique() {
        assertThat(API.path("paths").findValuesAsText("operationId")).hasSize(6).doesNotHaveDuplicates();
        for (String reference : API.findValuesAsText("$ref")) {
            assertThat(reference).startsWith("#/");
            assertThat(API.at(reference.substring(1)).isMissingNode()).as(reference).isFalse();
        }
    }

    @Test
    void openApiExamplesMatchTheirSchemas() {
        List<JsonNode> withExample = API.findParents("example");
        assertThat(withExample).hasSize(9);
        for (JsonNode content : withExample) {
            ObjectNode schema = content.path("schema").deepCopy();
            schema.set("components", API.path("components")); // las referencias apuntan a #/components
            assertThat(schema(schema, VersionFlag.V202012).validate(content.path("example")))
                    .as(content.path("example").toString()).isEmpty();
        }
    }

    /** El contrato que ya usa applications/lambdas/reservation_expiry: ruta, cabecera y una respuesta JSON. */
    @Test
    void expiryOperationKeepsTheContractOfTheFunction() {
        JsonNode operation = API.path("paths").path("/api/v1/internal/reservations/expire-timed-out").path("post");
        assertThat(operation.at("/security/0").has("internalToken")).isTrue();
        assertThat(API.at("/components/securitySchemes/internalToken/name").asText()).isEqualTo("X-Internal-Token");
        assertThat(operation.path("responses").path("200").path("content").has("application/json")).isTrue();
        assertThat(operation.path("responses").has("204")).isFalse();
    }

    private static JsonNode eventExamples() {
        return CHANNEL.at("/subscribe/message/examples");
    }

    private static void alter(JsonNode event, JsonNode change) {
        boolean remove = change.has("remove");
        String pointer = change.path(remove ? "remove" : "replace").asText();
        int lastSlash = pointer.lastIndexOf('/');
        ObjectNode parent = (ObjectNode) event.at(pointer.substring(0, lastSlash));
        String field = pointer.substring(lastSlash + 1);
        if (remove) {
            parent.remove(field);
        } else {
            parent.set(field, change.path("value"));
        }
    }

    private static JsonSchema schema(JsonNode definition, VersionFlag version) {
        var config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
        return JsonSchemaFactory.getInstance(version).getSchema(definition, config);
    }

    private static JsonNode document(String resource) {
        try (var stream = ReservationsContractTest.class.getResourceAsStream(resource)) {
            Object content = new Yaml().load(stream); // JSON también es YAML válido
            return JSON.valueToTree(content);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer " + resource, e);
        }
    }
}
