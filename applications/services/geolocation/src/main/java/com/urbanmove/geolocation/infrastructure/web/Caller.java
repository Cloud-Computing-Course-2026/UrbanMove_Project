package com.urbanmove.geolocation.infrastructure.web;

import java.util.Set;

/** Quién llama, según su token: una persona (id es su UUID) o un servicio (id es su nombre de cliente). */
record Caller(Type type, String id, Set<String> permissions) {
    enum Type { USER, SERVICE }

    static final String RENTALS = "rentals";

    static final String READ_ZONES = "geolocation.zones.read";
    static final String MANAGE_ZONES = "geolocation.zones.manage";
    static final String CHECK_PARKING = "geolocation.parking.check";

    boolean can(String permission) {
        return permissions.contains(permission);
    }

    boolean isPerson() {
        return type == Type.USER;
    }

    boolean isService(String name) {
        return type == Type.SERVICE && id.equals(name);
    }
}
