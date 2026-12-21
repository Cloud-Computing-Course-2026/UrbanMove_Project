package com.urbanmove.identity.model;

/** No sabemos quién es quien llama: credenciales o token incorrectos. La API responde 401. */
public class AuthenticationFailedException extends RuntimeException {
    public AuthenticationFailedException(String message) {
        super(message);
    }
}
