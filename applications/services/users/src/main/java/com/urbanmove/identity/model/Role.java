package com.urbanmove.identity.model;

import java.util.List;

/**
 * Roles de las personas y sus permisos. Asignar o liberar vehículos y consultar cuáles hay en
 * una zona (GEOLOCATION_MEMBERSHIP_READ) son permisos solo de servicios (ver el contrato del token).
 */
public enum Role {
    USER(Scope.FLEET_READ, Scope.GEOLOCATION_ZONES_READ),
    MAINTENANCE(Scope.FLEET_READ, Scope.FLEET_MAINTENANCE, Scope.GEOLOCATION_ZONES_READ),
    ADMIN(Scope.FLEET_READ, Scope.FLEET_INVENTORY, Scope.FLEET_AUDIT, Scope.FLEET_PURCHASE, Scope.FLEET_RELOCATE,
            Scope.GEOLOCATION_ZONES_READ, Scope.GEOLOCATION_ZONES_MANAGE);

    private final List<Scope> scopes;

    Role(Scope... scopes) {
        this.scopes = List.of(scopes);
    }

    public List<Scope> scopes() {
        return scopes;
    }
}
