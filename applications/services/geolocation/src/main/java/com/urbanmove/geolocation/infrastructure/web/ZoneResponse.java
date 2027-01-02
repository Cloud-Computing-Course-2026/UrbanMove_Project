package com.urbanmove.geolocation.infrastructure.web;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.urbanmove.geolocation.domain.Zone;
import java.util.List;
import java.util.UUID;

/** geofence ya es JSON, leído de una columna jsonb: se copia tal cual. */
record ZoneResponse(UUID id, String name, boolean active, boolean parkingAllowed, @JsonRawValue String geofence) {
    /** Un objeto y no una lista suelta: permite añadir paginación sin romper a los clientes. */
    record Zones(List<ZoneResponse> items) {
    }

    static ZoneResponse from(Zone zone) {
        return new ZoneResponse(zone.id(), zone.name(), zone.active(), zone.parkingAllowed(), zone.geofence());
    }
}
