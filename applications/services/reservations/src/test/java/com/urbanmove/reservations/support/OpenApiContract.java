package com.urbanmove.reservations.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import com.urbanmove.reservations.support.SimulatedServices.Call;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;

/** Compara una llamada con el OpenAPI de su dueño: si Flota cambia el contrato, estas pruebas fallan. */
public final class OpenApiContract {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path SERVICES = Path.of("..");
    public static final OpenApiContract FLEET = new OpenApiContract("fleet", VersionFlag.V7);
    public static final OpenApiContract USERS = new OpenApiContract("users", VersionFlag.V7);
    public static final OpenApiContract RESERVATIONS = new OpenApiContract("reservations", VersionFlag.V202012);

    private final JsonNode api;
    private final VersionFlag schemaVersion;

    private OpenApiContract(String service, VersionFlag schemaVersion) {
        this.schemaVersion = schemaVersion;
        Path file = SERVICES.resolve(service).resolve("src/main/resources/static/openapi.yaml");
        try {
            api = JSON.valueToTree(new Yaml().load(Files.readString(file)));
        } catch (IOException missing) {
            throw new UncheckedIOException(missing);
        }
    }

    public static void checkAll(List<Call> calls) {
        calls.forEach(call -> (call.isToken() ? USERS : FLEET).check(call));
    }

    public void check(Call call) {
        String name = call.method() + " " + call.path() + " " + call.status();
        JsonNode path = pathOf(call.path());
        JsonNode operation = path.path(call.method().toLowerCase());
        assertThat(operation.isObject()).as(name + ": operación").isTrue();

        List<JsonNode> parameters = new ArrayList<>();
        path.path("parameters").forEach(parameters::add);
        operation.path("parameters").forEach(parameters::add);
        for (JsonNode reference : parameters) {
            JsonNode parameter = resolve(reference);
            String value = call.headers().get(parameter.path("name").asText());
            if (parameter.path("in").asText().equals("header") && (value != null || parameter.path("required").asBoolean())) {
                assertThat(value).as(name + ": " + parameter.path("name")).isNotNull();
                assertValid(name, parameter.path("schema"), TextNode.valueOf(value));
            }
        }
        checkRequestBody(name, operation, call);
        if (call.status() != -1) {
            checkResponse(name, operation, call);
        }
    }

    private void checkRequestBody(String name, JsonNode operation, Call call) {
        if (!operation.has("requestBody")) {
            assertThat(call.body()).as(name + ": sin cuerpo").isEmpty();
            return;
        }
        String mediaType = call.headers().get("Content-Type");
        JsonNode content = resolve(operation.path("requestBody")).path("content").path(mediaType);
        assertThat(content.isObject()).as(name + ": " + mediaType).isTrue();
        assertValid(name, content.path("schema"), mediaType.endsWith("json") ? parse(call.body()) : form(call.body()));
    }

    private void checkResponse(String name, JsonNode operation, Call call) {
        JsonNode response = operation.path("responses").path(String.valueOf(call.status()));
        assertThat(response.isObject()).as(name + ": respuesta documentada").isTrue();
        response = resolve(response);
        Map.Entry<String, JsonNode> content = response.path("content").fields().next();
        assertValid(name, content.getValue().path("schema"), parse(call.responseBody()));
        if (response.path("headers").has("ETag")) {
            assertValid(name, resolve(response.path("headers").path("ETag")).path("schema"), TextNode.valueOf(call.etag()));
        }
    }

    /** Solo la respuesta: una petición mal hecha a propósito no puede cumplir el contrato. */
    public void checkResponse(String method, String path, int status, String mediaType, String body) {
        String name = method + " " + path + " " + status;
        JsonNode response = pathOf(path).path(method.toLowerCase()).path("responses").path(String.valueOf(status));
        assertThat(response.isObject()).as(name + ": respuesta documentada").isTrue();
        JsonNode content = resolve(response).path("content").path(mediaType);
        assertThat(content.isObject()).as(name + ": " + mediaType).isTrue();
        assertValid(name, content.path("schema"), parse(body));
    }

    private JsonNode pathOf(String requested) {
        if (api.path("paths").has(requested)) {
            return api.path("paths").path(requested);
        }
        for (Map.Entry<String, JsonNode> path : api.path("paths").properties()) {
            if (requested.matches(path.getKey().replaceAll("\\{[^}]+}", "[^/]+"))) {
                return path.getValue();
            }
        }
        throw new AssertionError("Ruta fuera del contrato: " + requested);
    }

    private JsonNode resolve(JsonNode node) {
        return node.has("$ref") ? api.at(node.path("$ref").asText().substring(1)) : node;
    }

    private void assertValid(String name, JsonNode schema, JsonNode value) {
        ObjectNode root = JSON.createObjectNode();
        root.set("components", api.path("components"));
        root.putArray("allOf").add(schema);
        var config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
        assertThat(JsonSchemaFactory.getInstance(schemaVersion).getSchema(root, config).validate(value))
                .as(name + " " + value).isEmpty();
    }

    private static JsonNode parse(String body) {
        try {
            return JSON.readTree(body);
        } catch (IOException malformed) {
            throw new UncheckedIOException(malformed);
        }
    }

    private static JsonNode form(String body) {
        ObjectNode fields = JSON.createObjectNode();
        for (String field : body.split("&")) {
            fields.put(field.split("=")[0], field.split("=")[1]);
        }
        return fields;
    }
}
