package com.urbanmove.geolocation.infrastructure.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;

/**
 * Cuerpo de alta y edición. Exige los campos exactos: si alguien envía active aquí, recibe un 400 en lugar de
 * creer que la zona ha cambiado de estado.
 */
record ZoneRequest(String name, boolean parkingAllowed, String geofence) {
    static ZoneRequest from(JsonNode body) {
        requireFields(body, Set.of("name", "parkingAllowed", "geofence"));
        JsonNode geofence = body.get("geofence");
        if (!body.get("name").isTextual() || !body.get("parkingAllowed").isBoolean()) {
            throw new InvalidRequestException("name debe ser un texto y parkingAllowed, true o false");
        }
        requireFields(geofence, Set.of("type", "coordinates"));
        return new ZoneRequest(body.get("name").textValue(), body.get("parkingAllowed").booleanValue(), geofence.toString());
    }

    /** Cuerpo del cambio de estado: {"active": true} o {"active": false}. */
    static boolean activeFrom(JsonNode body) {
        requireFields(body, Set.of("active"));
        if (!body.get("active").isBoolean()) {
            throw new InvalidRequestException("active debe ser true o false");
        }
        return body.get("active").booleanValue();
    }

    private static void requireFields(JsonNode node, Set<String> names) {
        if (!node.isObject() || node.size() != names.size() || !names.stream().allMatch(node::has)) {
            throw new InvalidRequestException("Se esperaban exactamente estos campos: "
                    + String.join(", ", names.stream().sorted().toList()));
        }
    }
}
