package com.urbanmove.identity.application;

import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.model.UserCredential;
import com.urbanmove.identity.tasks.IdentityTask;
import com.urbanmove.identity.viewmodel.CreateUserRequest;
import com.urbanmove.identity.viewmodel.UserResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operaciones reservadas a administradores: crear usuarios MAINTENANCE o ADMIN. */
@RestController
@RequestMapping("/admin")
public class AdminController {

    private final IdentityTask identityTask;
    private final Validator validator;

    public AdminController(IdentityTask identityTask, Validator validator) {
        this.identityTask = identityTask;
        this.validator = validator;
    }

    /**
     * 201 usuario creado · 400 datos o rol inválidos · 401 sin token o token inválido (no sabemos quién es) ·
     * 403 el token no es de ADMIN (sabemos quién es, pero no tiene permiso) · 409 email ya registrado.
     * El cuerpo se valida DESPUÉS de comprobar el permiso (por eso no se usa @Valid, que validaría antes):
     * a quien no es ADMIN no se le explica qué campos están mal.
     */
    @PostMapping("/users")
    public ResponseEntity<UserResponse> createUser(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @RequestBody CreateUserRequest request) {
        identityTask.requireRole(BearerTokens.extract(authorizationHeader), Role.ADMIN);

        Set<ConstraintViolation<CreateUserRequest>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }

        UserCredential user = identityTask.createUser(request.email(), request.password(), request.role());
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(user));
    }
}
