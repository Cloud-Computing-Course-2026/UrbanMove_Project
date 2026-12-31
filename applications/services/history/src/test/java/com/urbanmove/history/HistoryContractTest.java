package com.urbanmove.history;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.history.domain.ActivityType;
import java.io.IOException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

class HistoryContractTest {
    @Test
    void theOpenApiDocumentsEveryActivityType() throws IOException {
        try (var file = getClass().getResourceAsStream("/static/openapi.yaml")) {
            JsonNode api = new ObjectMapper().valueToTree(new Yaml().<Object>load(file));
            JsonNode activityType = api.at("/components/schemas/UserHistoryItem/properties/activityType");

            assertThat(activityType.path("examples")).extracting(JsonNode::asText)
                    .containsExactlyElementsOf(Stream.of(ActivityType.values()).map(Enum::name).toList());
            for (ActivityType type : ActivityType.values()) {
                assertThat(activityType.path("description").asText()).contains(type.name() + ":");
            }
        }
    }
}
