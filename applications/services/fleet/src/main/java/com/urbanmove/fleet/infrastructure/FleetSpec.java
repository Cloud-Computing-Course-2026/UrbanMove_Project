package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yaml.snakeyaml.Yaml;

/** Keep wire schemas and operation IDs shared during migration from the isolated v1 pilot. */
@RestController
@ConditionalOnProperty(name = "fleet.api-version", havingValue = "v2", matchIfMissing = true)
final class FleetSpec {
    private static final Map<String, String> PERMISSIONS = Map.ofEntries(
            Map.entry("listVehicles", "fleet.read"), Map.entry("getVehicle", "fleet.read"),
            Map.entry("vehicleHistory", "fleet.audit"), Map.entry("registerVehicle", "fleet.inventory"),
            Map.entry("editVehicle", "fleet.inventory"), Map.entry("retireVehicle", "fleet.inventory"),
            Map.entry("withdrawVehicle", "fleet.maintenance"),
            Map.entry("returnVehicleToService", "fleet.maintenance"),
            Map.entry("claimVehicle", "fleet.assign"), Map.entry("getAssignment", "fleet.assign fleet.release"),
            Map.entry("releaseVehicle", "fleet.release"),
            Map.entry("acquireVehicles", "fleet.purchase"), Map.entry("getPurchase", "fleet.purchase"));
    private final ObjectNode document;

    FleetSpec(ObjectMapper mapper) throws IOException {
        try (var stream = getClass().getResourceAsStream("/static/openapi.yaml")) {
            Object base = new Yaml().load(stream);
            document = mapper.valueToTree(base);
        }
        try (var stream = getClass().getResourceAsStream("/purchases.yaml")) {
            Object extra = new Yaml().load(stream);
            ObjectNode purchases = mapper.valueToTree(extra);
            ((ObjectNode) document.get("paths")).setAll((ObjectNode) purchases.get("paths"));
            ((ObjectNode) document.at("/components/schemas")).setAll((ObjectNode) purchases.get("schemas"));
        }
        var info = (ObjectNode) document.get("info");
        info.put("version", "2.1.0");
        info.put("description", "Bearer JWT for fleet. One of x-scopes required on every attempt. "
                + "Assignment operations require the service holder. Retired vehicles require fleet.inventory.");
        document.putArray("security").addObject().putArray("bearer");
        ((ObjectNode) document.get("components")).putObject("securitySchemes").putObject("bearer")
                .put("type", "http").put("scheme", "bearer").put("bearerFormat", "JWT");
        JsonNode paths = document.remove("paths");
        var secured = document.putObject("paths");
        paths.fields().forEachRemaining(entry -> {
            secured.set(entry.getKey().replace("/v1/", "/v2/"), entry.getValue());
            for (var op : entry.getValue()) {
                if (!op.has("operationId")) continue;
                String scopes = PERMISSIONS.get(op.get("operationId").asText());
                ((ObjectNode) op).putPOJO("x-scopes", List.of(scopes.split(" ")));
                var responses = (ObjectNode) op.get("responses");
                responses.putObject("401").put("description", "Missing or invalid Fleet access token");
                responses.putObject("403").put("description", "Permission or ownership denied");
            }
        });
    }

    @GetMapping("/openapi-v2.json")
    JsonNode specification() { return document; }
}
