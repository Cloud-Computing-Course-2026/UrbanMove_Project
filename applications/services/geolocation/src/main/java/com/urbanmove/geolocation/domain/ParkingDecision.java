package com.urbanmove.geolocation.domain;

import java.util.UUID;

/**
 * Respuesta a «¿se puede aparcar aquí?». zoneId es la zona que decide y refusal, el motivo del no (null si se puede).
 * Un fallo no es una decisión: se comunica con una excepción.
 */
public record ParkingDecision(UUID zoneId, Refusal refusal) {
    /** Los nombres forman parte del contrato. */
    public enum Refusal { ZONE_NOT_FOUND, ZONE_INACTIVE, PARKING_NOT_ALLOWED, OUTSIDE_ZONES }

    public static ParkingDecision in(Zone zone) {
        if (!zone.active()) {
            return new ParkingDecision(zone.id(), Refusal.ZONE_INACTIVE);
        }
        return new ParkingDecision(zone.id(), zone.parkingAllowed() ? null : Refusal.PARKING_NOT_ALLOWED);
    }

    public static ParkingDecision unknownZone(UUID zoneId) {
        return new ParkingDecision(zoneId, Refusal.ZONE_NOT_FOUND);
    }

    public static ParkingDecision outsideZones() {
        return new ParkingDecision(null, Refusal.OUTSIDE_ZONES);
    }

    public boolean allowed() {
        return refusal == null;
    }
}
