package com.urbanmove.identity.model;

import java.util.List;

/** Roles de las personas y sus permisos. FLEET_ASSIGN y FLEET_RELEASE son solo de servicios (ver el contrato del token). */
public enum Role {
    USER(Scope.FLEET_READ),
    MAINTENANCE(Scope.FLEET_READ, Scope.FLEET_MAINTENANCE),
    ADMIN(Scope.FLEET_READ, Scope.FLEET_INVENTORY, Scope.FLEET_AUDIT, Scope.FLEET_PURCHASE, Scope.FLEET_RELOCATE);

    private final List<Scope> scopes;

    Role(Scope... scopes) {
        this.scopes = List.of(scopes);
    }

    public List<Scope> scopes() {
        return scopes;
    }
}
