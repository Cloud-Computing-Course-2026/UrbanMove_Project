package com.urbanmove.geolocation.infrastructure.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/** Cuerpo de la comprobación: {"zoneId": ...} o {"latitude": ..., "longitude": ...}, nunca los dos. Lo que no venga es null. */
record ParkingRequest(UUID zoneId, Double longitude, Double latitude) {
    static ParkingRequest from(JsonNode body) {
        if (body.size() == 1 && body.has("zoneId")) {
            return new ParkingRequest(zoneId(body.get("zoneId")), null, null);
        }
        if (body.size() == 2 && body.has("latitude") && body.has("longitude")) {
            return new ParkingRequest(null, degrees(body, "longitude", 180), degrees(body, "latitude", 90));
        }
        throw new InvalidRequestException("Se esperaba latitude y longitude, o solo zoneId");
    }

    private static double degrees(JsonNode body, String name, int limit) {
        double value = body.get(name).isNumber() ? body.get(name).doubleValue() : Double.NaN;
        if (!(Math.abs(value) <= limit)) { // así también se rechaza NaN
            throw new InvalidRequestException(name + " debe ser un número entre -" + limit + " y " + limit);
        }
        return value;
    }

    /** UUID.fromString admite formas abreviadas, como "1-1-1-1-1". */
    private static UUID zoneId(JsonNode value) {
        try {
            UUID id = UUID.fromString(value.asText());
            if (value.isTextual() && id.toString().equalsIgnoreCase(value.textValue())) {
                return id;
            }
        } catch (IllegalArgumentException malformed) {
            // Se responde igual que con una forma abreviada.
        }
        throw new InvalidRequestException("zoneId debe ser un UUID");
    }
}
