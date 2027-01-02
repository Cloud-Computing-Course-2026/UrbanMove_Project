package com.urbanmove.identity.model;

import java.util.List;

/** Servicios que piden su propio token. Sus permisos están en el código: la configuración solo aporta id y secreto. */
public enum ServiceAccount {
    RESERVATIONS(TokenAudience.FOR_FLEET, Scope.FLEET_ASSIGN, Scope.FLEET_RELEASE, Scope.FLEET_HANDOFF),
    RENTALS(TokenAudience.FOR_RENTALS, Scope.FLEET_RELEASE, Scope.FLEET_START, Scope.GEOLOCATION_PARKING_CHECK),
    FLEET(TokenAudience.FOR_GEOLOCATION, Scope.GEOLOCATION_MEMBERSHIP_READ),
    RELOCATION_DEMAND(TokenAudience.FOR_ANALYTICS, Scope.ANALYTICS_RELOCATION_READ),
    RELOCATION_PROPOSAL(TokenAudience.FOR_FLEET, Scope.FLEET_RELOCATION_PROPOSE),
    FLEET_RELOCATION(TokenAudience.FOR_STATIONS, Scope.STATIONS_RELOCATION_MANAGE);

    private final List<String> audience;
    private final List<Scope> scopes;

    ServiceAccount(List<String> audience, Scope... scopes) {
        this.audience = audience;
        this.scopes = List.of(scopes);
    }

    public List<String> audience() {
        return audience;
    }

    public List<Scope> scopes() {
        return scopes;
    }
}
