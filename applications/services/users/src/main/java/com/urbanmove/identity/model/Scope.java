package com.urbanmove.identity.model;

import java.util.List;
import java.util.stream.Collectors;

/** Permisos que concede Identidad, con los nombres de la especificación de Flota (docs/contrato-token.md). */
public enum Scope {
    FLEET_READ("fleet.read"),
    FLEET_INVENTORY("fleet.inventory"),
    FLEET_HANDOFF("fleet.handoff"),
    FLEET_START("fleet.start"),
    FLEET_ASSIGN("fleet.assign"),
    FLEET_RELEASE("fleet.release"),
    FLEET_MAINTENANCE("fleet.maintenance"),
    FLEET_AUDIT("fleet.audit"),
    FLEET_PURCHASE("fleet.purchase"),
    FLEET_RELOCATE("fleet.relocate"),
    FLEET_RELOCATION_PROPOSE("fleet.relocation.propose"),
    ANALYTICS_RELOCATION_READ("analytics.relocation.read"),
    STATIONS_RELOCATION_MANAGE("stations.relocation.manage"),
    GEOLOCATION_ZONES_READ("geolocation.zones.read"),
    GEOLOCATION_ZONES_MANAGE("geolocation.zones.manage"),
    GEOLOCATION_MEMBERSHIP_READ("geolocation.membership.read"),
    GEOLOCATION_PARKING_CHECK("geolocation.parking.check");

    private final String value;

    Scope(String value) {
        this.value = value;
    }

    /** Formato del claim scope: permisos separados por espacios. */
    public static String format(List<Scope> scopes) {
        return scopes.stream().map(scope -> scope.value).collect(Collectors.joining(" "));
    }
}
