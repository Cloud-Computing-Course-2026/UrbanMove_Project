package com.urbanmove.geolocation.application;

import com.urbanmove.geolocation.domain.ParkingDecision;
import com.urbanmove.geolocation.domain.Zone;
import java.util.Comparator;
import java.util.UUID;

/** Caso de uso: decir si se puede aparcar en un punto o en una zona. Solo lee. */
public final class ParkingCheck {
    /** Primero las que prohíben. A igualdad, la de menor identificador, para responder siempre lo mismo. */
    private static final Comparator<Zone> FORBIDDEN_FIRST =
            Comparator.comparing(Zone::parkingAllowed).thenComparing(zone -> zone.id().toString());

    private final ZoneRepository zones;
    private final GeofenceRules geofences;

    public ParkingCheck(ZoneRepository zones, GeofenceRules geofences) {
        this.zones = zones;
        this.geofences = geofences;
    }

    public ParkingDecision inZone(UUID zoneId) {
        return zones.find(zoneId).map(ParkingDecision::in).orElseGet(() -> ParkingDecision.unknownZone(zoneId));
    }

    /** @throws ParkingCheckUnavailableException si no se puede leer el límite de alguna zona activa */
    public ParkingDecision atPoint(double longitude, double latitude) {
        return zones.findAll(false).stream()
                .filter(zone -> covers(zone, longitude, latitude))
                .min(FORBIDDEN_FIRST)
                .map(ParkingDecision::in)
                .orElseGet(ParkingDecision::outsideZones);
    }

    /** Ignorar una zona ilegible podría dar por bueno un punto que esa zona prohíbe. */
    private boolean covers(Zone zone, double longitude, double latitude) {
        try {
            return geofences.covers(zone.geofence(), longitude, latitude);
        } catch (UnusableGeofenceException unreadable) {
            throw new ParkingCheckUnavailableException(zone.id());
        }
    }
}
