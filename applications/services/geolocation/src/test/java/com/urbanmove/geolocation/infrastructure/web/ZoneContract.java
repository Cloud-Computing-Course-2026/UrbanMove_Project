package com.urbanmove.geolocation.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.yaml.snakeyaml.Yaml;

/** Compara las respuestas reales con static/openapi.yaml, como en Reservas. */
final class ZoneContract {
    private static final ObjectMapper JSON = new ObjectMapper();
    static final JsonNode API = JSON.valueToTree(
            new Yaml().<Object>load(ZoneContract.class.getResourceAsStream("/static/openapi.yaml")));

    private ZoneContract() {
    }

    static void checkResponse(String method, String path, int status, String mediaType, String body) {
        String name = method + " " + path + " " + status;
        JsonNode response = resolve(API.path("paths").path(path).path(method.toLowerCase())
                .path("responses").path(String.valueOf(status)));
        JsonNode content = response.path("content").path(mediaType);
        assertThat(content.isObject()).as(name + " " + mediaType + ": documentada").isTrue();
        try {
            assertValid(name, content.path("schema"), JSON.readTree(body));
        } catch (IOException malformed) {
            throw new UncheckedIOException(malformed);
        }
    }

    static void assertValid(String name, JsonNode schema, JsonNode value) {
        ObjectNode root = JSON.createObjectNode();
        root.set("components", API.path("components"));
        root.putArray("allOf").add(schema);
        var config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
        assertThat(JsonSchemaFactory.getInstance(VersionFlag.V202012).getSchema(root, config).validate(value))
                .as(name + " " + value).isEmpty();
    }

    private static JsonNode resolve(JsonNode node) {
        return node.has("$ref") ? API.at(node.path("$ref").asText().substring(1)) : node;
    }
}
