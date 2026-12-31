package com.urbanmove.identity.model;

import java.util.List;

/** Servicios que piden su propio token. Sus permisos están en el código: la configuración solo aporta id y secreto. */
public enum ServiceAccount {
    RESERVATIONS(Scope.FLEET_ASSIGN, Scope.FLEET_RELEASE, Scope.FLEET_HANDOFF),
    RENTALS(Scope.FLEET_RELEASE, Scope.FLEET_START);

    private final List<Scope> scopes;

    ServiceAccount(Scope... scopes) {
        this.scopes = List.of(scopes);
    }

    public List<Scope> scopes() {
        return scopes;
    }
}
