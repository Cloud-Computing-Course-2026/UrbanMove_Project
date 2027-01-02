package com.urbanmove.geolocation.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.junit.jupiter.api.Test;

/** El contrato es coherente por sí mismo (ADR-13). Las respuestas se comparan con él en ZoneApiTest y ParkingApiTest. */
class ZoneContractTest {
    @Test
    void referencesExistAndOperationsAreUnique() {
        assertThat(ZoneContract.API.path("paths").findValuesAsText("operationId")).hasSize(6).doesNotHaveDuplicates();
        for (String reference : ZoneContract.API.findValuesAsText("$ref")) {
            assertThat(ZoneContract.API.at(reference.substring(1)).isMissingNode()).as(reference).isFalse();
        }
    }

    @Test
    void examplesMatchTheirSchemas() {
        List<JsonNode> withExample = ZoneContract.API.findParents("example");
        assertThat(withExample).hasSize(4);
        withExample.forEach(content ->
                ZoneContract.assertValid("ejemplo", content.path("schema"), content.path("example")));
        List<JsonNode> withNamedExamples = ZoneContract.API.findParents("examples");
        assertThat(withNamedExamples).hasSize(2);
        withNamedExamples.forEach(content -> content.path("examples").forEach(example ->
                ZoneContract.assertValid("ejemplo", content.path("schema"), example.path("value"))));
    }
}
