package com.urbanmove.profiles.model;

import java.time.Instant;
import java.util.UUID;

/** Perfil de un usuario. userId es el sub del JWT de Identidad. */
public record UserProfile(UUID userId, ProfileDetails details, ProfileStatus status,
                          Instant createdAt, Instant updatedAt, Instant deactivatedAt) {

    public static UserProfile newProfile(UUID userId, ProfileDetails details, Instant now) {
        return new UserProfile(userId, details, ProfileStatus.ACTIVE, now, now, null);
    }

    public boolean isDeactivated() {
        return status == ProfileStatus.DEACTIVATED;
    }
}
