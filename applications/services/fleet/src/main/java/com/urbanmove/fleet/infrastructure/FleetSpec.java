package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yaml.snakeyaml.Yaml;

@RestController
final class FleetSpec {
    private final JsonNode document;

    FleetSpec(ObjectMapper mapper) throws IOException {
        try (var stream = getClass().getResourceAsStream("/static/openapi.yaml")) {
            document = mapper.valueToTree(new Yaml().load(stream));
        }
    }

    @GetMapping("/openapi-v3.json")
    JsonNode specification() { return document; }
}
