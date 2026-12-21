package com.urbanmove.profiles.tasks;

import com.urbanmove.profiles.tasks.ports.ProfileRepository;
import com.urbanmove.profiles.model.AuthenticatedUser;
import com.urbanmove.profiles.model.ForbiddenException;
import com.urbanmove.profiles.model.ProfileDeactivatedException;
import com.urbanmove.profiles.model.ProfileDetails;
import com.urbanmove.profiles.model.ProfileNotFoundException;
import com.urbanmove.profiles.model.UserProfile;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Casos de uso de los perfiles. El permiso se comprueba siempre antes de tocar la base de datos.
 * El perfil se crea de dos formas (evento UserRegistered o POST /profiles) y las dos son idempotentes:
 * con consistencia eventual entre servicios (Bases de datos p. 57 y 95), el POST permite al usuario
 * "leer sus propias escrituras" aunque el evento aún no haya llegado.
 */
@Service
public class ProfileTask {
    static final String OWN_PROFILE_MISSING = "Perfil aún no creado: créalo con POST /profiles";
    static final String PROFILE_MISSING = "El perfil no existe";

    private final ProfileRepository profiles;
    private final Clock clock;

    public ProfileTask(ProfileRepository profiles, Clock clock) {
        this.profiles = profiles;
        this.clock = clock;
    }

    /**
     * Crea el perfil del propio usuario. Si ya existía, solo rellena los campos vacíos: lo normal es que el evento
     * UserRegistered haya creado antes un perfil vacío, y los datos que envía el usuario no deben perderse.
     * Para cambiar un campo que ya tiene valor está PUT. Repetir el mismo POST no cambia nada.
     */
    public ProfileCreation createOwn(AuthenticatedUser user, ProfileDetails details) {
        ProfileDetails requested = details.withContactEmailIfMissing(user.email());
        boolean created = profiles.createIfAbsent(
                UserProfile.newProfile(user.userId(), requested, clock.instant()));
        if (!created) {
            fillMissingDetails(findExisting(user.userId(), PROFILE_MISSING), requested);
        }
        return new ProfileCreation(findExisting(user.userId(), PROFILE_MISSING), created);
    }

    private void fillMissingDetails(UserProfile existing, ProfileDetails requested) {
        boolean nothingToFill = existing.details().withMissingFrom(requested).equals(existing.details());
        if (existing.isDeactivated() || nothingToFill) {
            return; // sin escritura: updatedAt solo cambia si cambia algún dato
        }
        profiles.fillMissingDetails(existing.userId(), requested, clock.instant());
    }

    public UserProfile getOwn(AuthenticatedUser user) {
        return findExisting(user.userId(), OWN_PROFILE_MISSING);
    }

    public UserProfile get(AuthenticatedUser user, UUID userId) {
        requireAccess(user, userId);
        return findExisting(userId, PROFILE_MISSING);
    }

    /** Sustituye los datos editables (PUT). Un perfil dado de baja no se modifica (409). */
    public UserProfile update(AuthenticatedUser user, UUID userId, ProfileDetails details) {
        requireAccess(user, userId);
        if (findExisting(userId, PROFILE_MISSING).isDeactivated()) {
            throw new ProfileDeactivatedException();
        }
        profiles.updateDetails(userId, details, clock.instant());
        return findExisting(userId, PROFILE_MISSING);
    }

    /** Baja lógica, idempotente: dar de baja un perfil ya dado de baja no es un error. */
    public void deactivate(AuthenticatedUser user, UUID userId) {
        requireAccess(user, userId);
        findExisting(userId, PROFILE_MISSING);
        profiles.deactivate(userId, clock.instant());
    }

    /** Comprobación de permiso común: separada de la lógica para que el controlador la use antes de validar. */
    public void requireAccess(AuthenticatedUser user, UUID userId) {
        if (!user.canAccessProfileOf(userId)) {
            throw new ForbiddenException("Solo el propietario del perfil o un ADMIN pueden acceder a él");
        }
    }

    private UserProfile findExisting(UUID userId, String missingMessage) {
        return profiles.findById(userId).orElseThrow(() -> new ProfileNotFoundException(missingMessage));
    }

    /** Resultado de POST /profiles: created distingue 201 de 200. */
    public record ProfileCreation(UserProfile profile, boolean created) { }
}
