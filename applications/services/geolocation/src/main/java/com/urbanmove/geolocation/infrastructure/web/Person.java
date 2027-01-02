package com.urbanmove.geolocation.infrastructure.web;

import java.util.Set;
import java.util.UUID;

/** Quién llama, según su token. */
record Person(UUID id, Set<String> permissions) {
    static final String READ_ZONES = "geolocation.zones.read";
    static final String MANAGE_ZONES = "geolocation.zones.manage";

    boolean can(String permission) {
        return permissions.contains(permission);
    }
}
