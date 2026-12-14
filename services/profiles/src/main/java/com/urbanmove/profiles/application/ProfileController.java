package com.urbanmove.profiles.application;

import com.urbanmove.profiles.model.AuthenticatedUser;
import com.urbanmove.profiles.tasks.ProfileTask;
import com.urbanmove.profiles.tasks.ProfileTask.ProfileCreation;
import com.urbanmove.profiles.viewmodel.ProfileRequest;
import com.urbanmove.profiles.viewmodel.ProfileResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.net.URI;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API de perfiles. Orden en cada petición: 1) autenticar (401), 2) comprobar permiso (403), 3) validar el
 * cuerpo (400). Por eso el cuerpo se valida a mano y no con @Valid, que se ejecutaría antes que todo lo demás:
 * quien no tiene permiso no recibe detalles de validación (mismo criterio que /admin/users en identity).
 */
@RestController
@RequestMapping("/profiles")
public class ProfileController {
    private static final String AUTHORIZATION = "Authorization";

    private final ProfileTask profileTask;
    private final RequestAuthentication authentication;
    private final Validator validator;

    public ProfileController(ProfileTask profileTask, RequestAuthentication authentication, Validator validator) {
        this.profileTask = profileTask;
        this.authentication = authentication;
        this.validator = validator;
    }

    /** 201 si lo crea · 200 si ya existía (rellena los campos vacíos) · 400 · 401. */
    @PostMapping
    public ResponseEntity<ProfileResponse> create(
            @RequestHeader(value = AUTHORIZATION, required = false) String authorizationHeader,
            @RequestBody(required = false) ProfileRequest request) {
        AuthenticatedUser user = authentication.authenticate(authorizationHeader);
        ProfileRequest body = orEmpty(request);
        validate(body);
        ProfileCreation creation = profileTask.createOwn(user, body.toDetails());
        ProfileResponse response = ProfileResponse.from(creation.profile());
        return creation.created()
                ? ResponseEntity.created(URI.create("/profiles/" + user.userId())).body(response)
                : ResponseEntity.ok(response);
    }

    /** 200 · 401 · 404 con indicación de crearlo con POST (puede que el evento UserRegistered aún no haya llegado). */
    @GetMapping("/me")
    public ProfileResponse getOwn(@RequestHeader(value = AUTHORIZATION, required = false) String authorizationHeader) {
        return ProfileResponse.from(profileTask.getOwn(authentication.authenticate(authorizationHeader)));
    }

    /** 200 · 401 · 403 si no es el propietario ni ADMIN · 404. */
    @GetMapping("/{userId}")
    public ProfileResponse get(@RequestHeader(value = AUTHORIZATION, required = false) String authorizationHeader,
                               @PathVariable UUID userId) {
        return ProfileResponse.from(profileTask.get(authentication.authenticate(authorizationHeader), userId));
    }

    /** 200 · 400 · 401 · 403 · 404 · 409 si está dado de baja. */
    @PutMapping("/{userId}")
    public ProfileResponse update(@RequestHeader(value = AUTHORIZATION, required = false) String authorizationHeader,
                                  @PathVariable UUID userId, @RequestBody(required = false) ProfileRequest request) {
        AuthenticatedUser user = authentication.authenticate(authorizationHeader);
        profileTask.requireAccess(user, userId);
        ProfileRequest body = orEmpty(request);
        validate(body);
        return ProfileResponse.from(profileTask.update(user, userId, body.toDetails()));
    }

    /** 204 (baja lógica, idempotente) · 401 · 403 · 404. */
    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> deactivate(
            @RequestHeader(value = AUTHORIZATION, required = false) String authorizationHeader,
            @PathVariable UUID userId) {
        profileTask.deactivate(authentication.authenticate(authorizationHeader), userId);
        return ResponseEntity.noContent().build();
    }

    /** Sin cuerpo equivale a un perfil vacío: el usuario puede crear su perfil con un POST sin datos. */
    private ProfileRequest orEmpty(ProfileRequest request) {
        return request != null ? request : new ProfileRequest(null, null, null, null, null);
    }

    private void validate(ProfileRequest request) {
        Set<ConstraintViolation<ProfileRequest>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
