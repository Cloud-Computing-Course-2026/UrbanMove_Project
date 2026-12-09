package com.urbanmove.identity.application;

import com.urbanmove.identity.model.UserCredential;
import com.urbanmove.identity.tasks.IdentityTask;
import com.urbanmove.identity.viewmodel.AuthResponse;
import com.urbanmove.identity.viewmodel.LoginRequest;
import com.urbanmove.identity.viewmodel.RegisterRequest;
import com.urbanmove.identity.viewmodel.UserResponse;
import com.urbanmove.identity.viewmodel.VerifyResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Los errores no se tratan aquí: las excepciones de dominio las traduce ApiErrors a ProblemDetail. */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final IdentityTask identityTask;

    public AuthController(IdentityTask identityTask) {
        this.identityTask = identityTask;
    }

    /** 201 con el usuario creado · 400 datos inválidos · 409 email ya registrado. */
    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
        UserCredential user = identityTask.register(request.email(), request.password());
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(user));
    }

    /** 200 con el token · 400 datos inválidos · 401 credenciales inválidas (mismo mensaje exista o no el email). */
    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return new AuthResponse(identityTask.login(request.email(), request.password()));
    }

    /** 200 con userId, email y rol del portador · 401 sin token o token inválido. */
    @GetMapping("/verify")
    public VerifyResponse verify(@RequestHeader(value = "Authorization", required = false) String authorizationHeader) {
        return VerifyResponse.from(identityTask.verify(BearerTokens.extract(authorizationHeader)));
    }
}
