package com.urbanmove.geolocation.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;

/** GeoJSON in longitude/latitude order. Prepare once for all candidates in the batch. */
public final class GeoFence {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    private static final GeometryFactory FACTORY = new GeometryFactory();
    private final PreparedGeometry area;

    private GeoFence(Geometry geometry) {
        if (geometry.isEmpty() || !geometry.isValid()) {
            throw new IllegalArgumentException("Invalid geofence topology");
        }
        area = PreparedGeometryFactory.prepare(geometry);
    }

    public static GeoFence parse(String json) {
        try {
            JsonNode root = JSON.readTree(json);
            JsonNode coordinates = root.path("coordinates");
            return switch (root.path("type").asText()) {
                case "Polygon" -> new GeoFence(polygon(coordinates));
                case "MultiPolygon" -> {
                    requireArray(coordinates);
                    Polygon[] polygons = new Polygon[coordinates.size()];
                    for (int i = 0; i < polygons.length; i++) {
                        polygons[i] = polygon(coordinates.get(i));
                    }
                    yield new GeoFence(FACTORY.createMultiPolygon(polygons));
                }
                default -> throw new IllegalArgumentException("Unsupported geofence type");
            };
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid geofence JSON", e);
        }
    }

    public boolean covers(double longitude, double latitude) {
        return area.covers(FACTORY.createPoint(new Coordinate(longitude, latitude)));
    }

    private static Polygon polygon(JsonNode rings) {
        requireArray(rings);
        LinearRing shell = ring(rings.get(0));
        LinearRing[] holes = new LinearRing[rings.size() - 1];
        for (int i = 0; i < holes.length; i++) {
            holes[i] = ring(rings.get(i + 1));
        }
        return FACTORY.createPolygon(shell, holes);
    }

    private static LinearRing ring(JsonNode positions) {
        requireArray(positions);
        Coordinate[] points = new Coordinate[positions.size()];
        for (int i = 0; i < points.length; i++) {
            JsonNode position = positions.get(i);
            if (!position.isArray() || position.size() != 2
                    || !position.get(0).isNumber() || !position.get(1).isNumber()) {
                throw new IllegalArgumentException("Expected a longitude/latitude pair");
            }
            double x = position.get(0).doubleValue();
            double y = position.get(1).doubleValue();
            if (!Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > 180 || Math.abs(y) > 90) {
                throw new IllegalArgumentException("Position out of range");
            }
            points[i] = new Coordinate(x, y);
        }
        return FACTORY.createLinearRing(points);
    }

    private static void requireArray(JsonNode node) {
        if (!node.isArray() || node.isEmpty()) {
            throw new IllegalArgumentException("Missing geofence coordinates");
        }
    }
}
