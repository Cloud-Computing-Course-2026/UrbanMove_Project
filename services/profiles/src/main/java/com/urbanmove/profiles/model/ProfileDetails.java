package com.urbanmove.profiles.model;

/** Datos que el usuario puede editar de su perfil. */
public record ProfileDetails(String contactEmail, String displayName, String phone,
                             ContactMethod preferredContactMethod, String preferredVehicleType) {

    public static ProfileDetails empty() {
        return new ProfileDetails(null, null, null, null, null);
    }

    /** Estos datos, completando los campos vacíos con los de other. Un campo con valor nunca se sustituye. */
    public ProfileDetails withMissingFrom(ProfileDetails other) {
        return new ProfileDetails(
                firstPresent(contactEmail, other.contactEmail),
                firstPresent(displayName, other.displayName),
                firstPresent(phone, other.phone),
                firstPresent(preferredContactMethod, other.preferredContactMethod),
                firstPresent(preferredVehicleType, other.preferredVehicleType));
    }

    private static <T> T firstPresent(T current, T candidate) {
        return current != null ? current : candidate;
    }

    public ProfileDetails withContactEmailIfMissing(String email) {
        return contactEmail != null ? this
                : new ProfileDetails(email, displayName, phone, preferredContactMethod, preferredVehicleType);
    }
}
