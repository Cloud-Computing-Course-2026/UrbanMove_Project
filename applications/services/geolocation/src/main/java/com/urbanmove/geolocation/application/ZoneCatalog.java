package com.urbanmove.geolocation.application;

import com.urbanmove.geolocation.domain.InvalidZoneException;
import com.urbanmove.geolocation.domain.Zone;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** Casos de uso del catálogo de zonas. Quién puede usar cada uno se decide antes, con los permisos del token. */
public final class ZoneCatalog {
    private final ZoneRepository zones;
    private final GeofenceRules geofences;
    private final Supplier<UUID> newId;

    public ZoneCatalog(ZoneRepository zones, GeofenceRules geofences, Supplier<UUID> newId) {
        this.zones = zones;
        this.geofences = geofences;
        this.newId = newId;
    }

    public List<Zone> list(boolean includeInactive) {
        return zones.findAll(includeInactive);
    }

    /** Para quien no ve las inactivas, una zona inactiva no existe. */
    public Zone get(UUID id, boolean includeInactive) {
        return zones.find(id).filter(zone -> zone.active() || includeInactive).orElseThrow(ZoneNotFoundException::new);
    }

    public Zone create(String name, boolean parkingAllowed, String geofence) {
        requireValid(geofence);
        return zones.insert(Zone.draft(newId.get(), name, parkingAllowed, geofence));
    }

    public Zone edit(UUID id, String name, boolean parkingAllowed, String geofence) {
        requireValid(geofence);
        Zone edited = get(id, true).edited(name, parkingAllowed, geofence);
        return zones.updateDetails(edited).orElseThrow(ZoneNotFoundException::new);
    }

    public Zone changeStatus(UUID id, boolean active) {
        if (active && !geofences.isUsable(get(id, true).geofence())) {
            throw new UnusableGeofenceException();
        }
        return zones.updateStatus(id, active).orElseThrow(ZoneNotFoundException::new);
    }

    private void requireValid(String geofence) {
        if (!geofences.isUsable(geofence)) {
            throw new InvalidZoneException("La geocerca debe ser un Polygon o MultiPolygon de GeoJSON, con anillos "
                    + "cerrados que no se crucen y posiciones [longitud, latitud]");
        }
    }
}
