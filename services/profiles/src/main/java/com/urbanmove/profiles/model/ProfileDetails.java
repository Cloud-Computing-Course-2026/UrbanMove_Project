package com.urbanmove.profiles.model;

/** Datos que el usuario puede editar de su perfil. */
public record ProfileDetails(String contactEmail, String displayName, String phone,
                             ContactMethod preferredContactMethod, String preferredVehicleType) {

    public static ProfileDetails empty() {
        return new ProfileDetails(null, null, null, null, null);
    }

    public ProfileDetails withContactEmailIfMissing(String email) {
        return contactEmail != null ? this
                : new ProfileDetails(email, displayName, phone, preferredContactMethod, preferredVehicleType);
    }
}
