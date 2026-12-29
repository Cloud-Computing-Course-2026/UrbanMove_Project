package com.urbanmove.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** Draft contract checks only: no claim of implemented handoff or distributed safety. */
class FleetHandoffContractTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path DRAFT = Path.of("docs", "f11");

    private JsonNode document(String name) throws Exception {
        try (var stream = Files.newInputStream(DRAFT.resolve(name))) {
            return JSON.valueToTree(new Yaml().load(stream));
        }
    }

    private JsonSchema schema(JsonNode node) {
        var config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
        JsonNode normalized = node.deepCopy();
        normalizeOpenApiNullable(normalized);
        return JsonSchemaFactory.getInstance(VersionFlag.V7).getSchema(normalized, config);
    }

    // OpenAPI 3.0 nullable is not a Draft 7 keyword. Preserve its semantics in tests.
    private void normalizeOpenApiNullable(JsonNode node) {
        if (node.isObject() && node.path("nullable").asBoolean() && node.path("type").isTextual()) {
            var object = (ObjectNode) node;
            String type = object.get("type").asText();
            object.remove("nullable");
            object.putArray("type").add(type).add("null");
        }
        for (JsonNode child : node) normalizeOpenApiNullable(child);
    }

    private JsonSchema apiSchema(JsonNode api, String name) {
        ObjectNode node = api.at("/components/schemas/" + name).deepCopy();
        node.set("components", api.get("components"));
        return schema(node);
    }

    @Test
    void referencesResolveAndEveryMutationHasAuthenticationAndPreconditions() throws Exception {
        var api = document("openapi.yaml");
        assertThat(api.path("x-status").asText()).isEqualTo("proposed");
        assertThat(api.path("security").isEmpty()).isFalse();
        assertThat(api.path("paths").findValuesAsText("operationId")).hasSize(17).doesNotHaveDuplicates();
        for (String route : api.path("paths").properties().stream().map(java.util.Map.Entry::getKey).toList()) {
            assertThat(route).startsWith("/api/v3/fleet/");
        }
        for (String ref : api.findValuesAsText("$ref")) {
            assertThat(ref).startsWith("#/");
            assertThat(api.at(ref.substring(1)).isMissingNode()).as(ref).isFalse();
        }
        for (JsonNode path : api.path("paths")) {
            if (!path.has("put")) continue;
            var operation = path.get("put");
            assertThat(operation.path("x-scopes").isEmpty()).isFalse();

            if (!java.util.Set.of("prepareAssignmentHandoff", "completeAssignmentHandoff",
                    "abortAssignmentHandoff", "releaseAssignmentControl").contains(operation.path("operationId").asText())) continue;
            assertThat(operation.path("parameters").findValuesAsText("$ref"))
                    .contains("#/components/parameters/IfMatch");
            for (String code : new String[]{"401", "403", "409", "412", "428", "503"}) {
                assertThat(operation.path("responses").has(code)).as(code).isTrue();
            }
        }
    }

    @Test
    void inheritedVehicleOperationsKeepVehiclePreconditionsAndErrorShape() throws Exception {
        var api = document("openapi.yaml");
        JsonNode existing;
        try (var stream = getClass().getResourceAsStream("/static/openapi.yaml")) {
            existing = JSON.valueToTree(new Yaml().load(stream));
        }
        assertThat(api.at("/components/parameters/ExistingIfMatch"))
                .isEqualTo(existing.at("/components/parameters/IfMatch"));
        assertThat(api.at("/components/schemas/ExistingProblem"))
                .isEqualTo(existing.at("/components/schemas/Problem"));
        for (var entry : api.path("paths").properties()) {
            if (!entry.getKey().contains("/vehicles")) continue;
            var refs = entry.getValue().findValuesAsText("$ref");
            assertThat(refs).doesNotContain("#/components/parameters/IfMatch",
                    "#/components/responses/StaleVersion", "#/components/responses/NotFound");
            if (entry.getValue().has("patch") || entry.getKey().contains("/withdrawals/")
                    || entry.getKey().endsWith("/retirement")) {
                assertThat(refs).contains("#/components/parameters/ExistingIfMatch");
            }
        }
    }

    @Test
    void examplesValidateAndMalformedOrUnsafeRequestsAreRejected() throws Exception {
        var api = document("openapi.yaml");
        var examples = document("examples.json");
        for (JsonNode example : examples.path("valid")) {
            assertThat(apiSchema(api, example.path("schema").asText()).validate(example.get("value")))
                    .as(example.path("name").asText()).isEmpty();
        }
        for (JsonNode example : examples.path("invalid")) {
            assertThat(apiSchema(api, example.path("schema").asText()).validate(example.get("value")))
                    .as(example.path("name").asText()).isNotEmpty();
        }
        for (JsonNode content : api.findParents("example")) {
            if (!content.has("schema")) continue;
            ObjectNode embedded = content.path("schema").deepCopy();
            embedded.set("components", api.get("components"));
            assertThat(schema(embedded).validate(content.get("example"))).isEmpty();
        }
    }

    @Test
    void documentedReplayPreservesReceiptAndDiffersFromLatestRead() throws Exception {
        var api = document("openapi.yaml");
        for (JsonNode replay : document("examples.json").path("replays")) {
            assertThat(replay.get("replay")).isEqualTo(replay.get("original"));
            assertThat(replay.at("/getHandoff/body/phase").asText()).isEqualTo("TRANSFERRED");
            assertThat(replay.at("/replay/body/phase").asText()).isEqualTo("PREPARED");
            for (String response : new String[]{"original", "replay", "getHandoff"}) {
                assertThat(apiSchema(api, "HandoffReceipt").validate(replay.path(response).get("body"))).isEmpty();
                assertThat(schema(api.at("/components/headers/ControlETag/schema"))
                        .validate(replay.path(response).get("etag"))).isEmpty();
            }
        }
    }

    @Test
    void eventHasSeparateSchemaAndRejectsPrivateFieldsAndVehicleEventType() throws Exception {
        var async = document("asyncapi.yaml");
        var channel = async.path("channels").path("urbanmove.fleet.AssignmentHandoffChanged.v1");
        var message = channel.at("/subscribe/message");
        assertThat(message.at("/payload/$ref").asText()).isEqualTo("./handoff.v1.schema.json");
        var validator = schema(document("handoff.v1.schema.json"));
        ObjectNode event = message.at("/examples/0/payload").deepCopy();
        assertThat(validator.validate(event)).isEmpty();
        assertThat(event.get("subject")).isEqualTo(event.at("/data/operationId"));
        assertThat(event.get("correlationid")).isEqualTo(event.at("/data/handoffId"));
        for (String phase : new String[]{"PREPARED", "TRANSFERRED", "ABORTED"}) {
            ((ObjectNode) event.get("data")).put("phase", phase);
            assertThat(validator.validate(event)).isEmpty();
        }
        ((ObjectNode) event.get("data")).put("userId", "private");
        assertThat(validator.validate(event)).isNotEmpty();
        ((ObjectNode) event.get("data")).remove("userId");
        event.put("type", "urbanmove.fleet.VehicleAssigned.v1");
        assertThat(validator.validate(event)).isNotEmpty();
    }
}
