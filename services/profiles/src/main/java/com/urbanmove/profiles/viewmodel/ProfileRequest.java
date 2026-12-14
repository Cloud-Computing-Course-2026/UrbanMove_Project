package com.urbanmove.profiles.viewmodel;

import com.urbanmove.profiles.model.ContactMethod;
import com.urbanmove.profiles.model.ProfileDetails;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cuerpo de POST y PUT /profiles. Todos los campos son opcionales; en PUT, un campo ausente queda vacío. */
public record ProfileRequest(
        @Email @Size(max = 254) String contactEmail,
        @Size(max = 100) String displayName,
        @Pattern(regexp = "\\+?[0-9 ]{6,19}", message = "debe tener entre 6 y 19 dígitos, con + opcional")
        String phone,
        ContactMethod preferredContactMethod,
        @Pattern(regexp = "[A-Z_]{1,20}", message = "debe estar en mayúsculas, p. ej. SCOOTER")
        String preferredVehicleType) {

    /** Se recortan los espacios del email al leer el JSON, antes de validar (como en identity). */
    public ProfileRequest {
        contactEmail = contactEmail == null ? null : contactEmail.strip();
    }

    public ProfileDetails toDetails() {
        return new ProfileDetails(contactEmail, displayName, phone, preferredContactMethod, preferredVehicleType);
    }
}
