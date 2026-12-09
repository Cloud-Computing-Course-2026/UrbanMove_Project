package com.urbanmove.identity.application;

import com.urbanmove.identity.model.AuthenticatedUser;
import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.tasks.IdentityTask;
import com.urbanmove.identity.viewmodel.RegisterRequest;
import com.urbanmove.identity.viewmodel.LoginRequest;
import com.urbanmove.identity.viewmodel.AuthResponse;
import com.urbanmove.identity.viewmodel.VerifyResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final IdentityTask identityTask;

    public AuthController(IdentityTask identityTask) {
        this.identityTask = identityTask;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest req) {
        try {
            identityTask.register(req.email(), req.password());
            return ResponseEntity.status(201).body("Usuario registrado con éxito");
        } catch (UserAlreadyExistsException e) {
            // 409: la petición es correcta, pero choca con el estado actual (email ya registrado).
            return ResponseEntity.status(409).body(e.getMessage());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest req) {
        try {
            String token = identityTask.login(req.email(), req.password());
            return ResponseEntity.ok(new AuthResponse(token));
        } catch (SecurityException e) {
            return ResponseEntity.status(401).body(e.getMessage());
        }
    }

    @GetMapping("/verify")
    public ResponseEntity<?> verify(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return ResponseEntity.status(401).body("Falta el token Bearer");
        }
        String token = authHeader.substring(7);
        try {
            AuthenticatedUser user = identityTask.verify(token);
            return ResponseEntity.ok(VerifyResponse.from(user));
        } catch (Exception e) {
            return ResponseEntity.status(401).body("Token manipulado o expirado");
        }
    }

    @GetMapping("/health")
    public ResponseEntity<?> healthCheck() {
        return ResponseEntity.ok("Identity Service is up and running on port 8100");
    }
}