package com.urbanmove.identity.application;

import com.urbanmove.identity.model.AuthenticatedUser;
import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.tasks.IdentityTask;
import com.urbanmove.identity.viewmodel.CreateUserRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Operaciones reservadas a administradores: crear usuarios MAINTENANCE o ADMIN. */
@RestController
@RequestMapping("/admin")
public class AdminController {

    private final IdentityTask identityTask;

    public AdminController(IdentityTask identityTask) {
        this.identityTask = identityTask;
    }

    @PostMapping("/users")
    public ResponseEntity<?> createUser(@RequestHeader(value = "Authorization", required = false) String authHeader,
                                        @RequestBody CreateUserRequest req) {
        // 401: no sabemos quién es (sin token o token inválido/expirado).
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return ResponseEntity.status(401).body("Falta el token Bearer");
        }
        AuthenticatedUser caller;
        try {
            caller = identityTask.verify(authHeader.substring(7));
        } catch (Exception e) {
            return ResponseEntity.status(401).body("Token manipulado o expirado");
        }
        // 403: sabemos quién es, pero no tiene permiso.
        if (caller.role() != Role.ADMIN) {
            return ResponseEntity.status(403).body("Solo un administrador puede crear usuarios con rol");
        }

        try {
            identityTask.createUser(req.email(), req.password(), req.role());
            return ResponseEntity.status(201).body("Usuario creado con rol " + req.role());
        } catch (UserAlreadyExistsException e) {
            // 409: la petición es correcta, pero choca con el estado actual (email ya registrado).
            return ResponseEntity.status(409).body(e.getMessage());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
