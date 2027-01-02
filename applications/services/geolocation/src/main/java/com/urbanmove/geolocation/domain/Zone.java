package com.urbanmove.geolocation.domain;

import java.util.UUID;

/** Zona de la ciudad. geofence es su límite en GeoJSON; si es válido lo decide el puerto GeofenceRules. */
public record Zone(UUID id, String name, boolean active, boolean parkingAllowed, String geofence) {
    public static final int MAX_NAME_LENGTH = 100;

    /** Una zona nueva nace inactiva: se revisa antes de ofrecerla. */
    public static Zone draft(UUID id, String name, boolean parkingAllowed, String geofence) {
        return new Zone(id, validName(name), false, parkingAllowed, geofence);
    }

    public Zone edited(String newName, boolean newParkingAllowed, String newGeofence) {
        return new Zone(id, validName(newName), active, newParkingAllowed, newGeofence);
    }

    /** Solo se exige al escribir: una zona insertada a mano antes de la API se puede leer y corregir. */
    private static String validName(String name) {
        String stripped = name.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_NAME_LENGTH
                || stripped.chars().anyMatch(Character::isISOControl)) {
            throw new InvalidZoneException("El nombre debe tener entre 1 y " + MAX_NAME_LENGTH + " caracteres");
        }
        return stripped;
    }
}
