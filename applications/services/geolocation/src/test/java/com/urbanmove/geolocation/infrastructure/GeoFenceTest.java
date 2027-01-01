package com.urbanmove.geolocation.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GeoFenceTest {
    @Test
    void includesOuterAndInnerBoundariesButExcludesHoleInterior() {
        GeoFence fence = GeoFence.parse("""
                {"type":"Polygon","coordinates":[
                    [[-16,27],[-14,27],[-14,29],[-16,29],[-16,27]],
                    [[-15,28],[-15,28.5],[-14.5,28.5],[-14.5,28],[-15,28]]
                ]}
                """);
        assertThat(fence.covers(-15.5, 28)).isTrue();
        assertThat(fence.covers(-16, 27)).isTrue();
        assertThat(fence.covers(-16, 28)).isTrue();
        assertThat(fence.covers(-15, 28.25)).isTrue();
        assertThat(fence.covers(-14.75, 28.25)).isFalse();
        assertThat(fence.covers(28, -15.5)).isFalse();
    }

    @Test
    void multipolygonDoesNotIncludeTheGapOrTheWholeBoundingBox() {
        GeoFence fence = GeoFence.parse("""
                {"type":"MultiPolygon","coordinates":[
                    [[[0,0],[1,0],[0,1],[0,0]]],
                    [[[3,0],[4,0],[3,1],[3,0]]]
                ]}
                """);
        assertThat(fence.covers(0.25, 0.25)).isTrue();
        assertThat(fence.covers(3.25, 0.25)).isTrue();
        assertThat(fence.covers(0.9, 0.9)).isFalse();
        assertThat(fence.covers(2, 0)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{", "null", "{}", "{\"type\":\"Point\"}",
            "{\"type\":\"MultiPolygon\",\"coordinates\":[]}",
            "{\"type\":\"Polygon\",\"coordinates\":[[]]}",
            "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,0],[0,1],[2,2]]]}",
            "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,1],[1,0],[0,1],[0,0]]]}",
            "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[1,0],[0,91],[0,0]]]}",
            "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[181,0],[0,1],[0,0]]]}",
            "{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[null,0],[0,1],[0,0]]]}"
    })
    void rejectsUnusableGeofences(String json) {
        assertThatThrownBy(() -> GeoFence.parse(json)).isInstanceOf(IllegalArgumentException.class);
    }
}
