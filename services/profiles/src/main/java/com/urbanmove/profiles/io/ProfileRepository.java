package com.urbanmove.profiles.io;

import com.urbanmove.profiles.model.ProfileDetails;
import com.urbanmove.profiles.model.UserProfile;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ProfileRepository {
    /** Inserta el perfil si no existe (fuera de transacción). @return true si lo ha creado, false si ya existía */
    boolean createIfAbsent(UserProfile profile);

    /** Inserta el perfil. @throws org.springframework.dao.DuplicateKeyException si ya existe */
    void insert(UserProfile profile);

    Optional<UserProfile> findById(UUID userId);

    void updateDetails(UUID userId, ProfileDetails details, Instant updatedAt);

    /** Rellena solo los campos que están vacíos en la BD; nunca sustituye un valor ni toca un perfil dado de baja. */
    void fillMissingDetails(UUID userId, ProfileDetails details, Instant updatedAt);

    /** Baja lógica: solo cambia el estado. @return true si estaba activo */
    boolean deactivate(UUID userId, Instant deactivatedAt);
}
