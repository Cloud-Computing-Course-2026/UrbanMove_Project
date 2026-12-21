package com.urbanmove.profiles.viewmodel;

import com.urbanmove.profiles.model.ContactMethod;
import com.urbanmove.profiles.model.ProfileStatus;
import com.urbanmove.profiles.model.UserProfile;
import java.time.Instant;
import java.util.UUID;

public record ProfileResponse(UUID userId, String contactEmail, String displayName, String phone,
                              ContactMethod preferredContactMethod, String preferredVehicleType,
                              ProfileStatus status, Instant createdAt, Instant updatedAt, Instant deactivatedAt) {

    public static ProfileResponse from(UserProfile profile) {
        return new ProfileResponse(profile.userId(), profile.details().contactEmail(), profile.details().displayName(),
                profile.details().phone(), profile.details().preferredContactMethod(),
                profile.details().preferredVehicleType(), profile.status(), profile.createdAt(), profile.updatedAt(),
                profile.deactivatedAt());
    }
}
