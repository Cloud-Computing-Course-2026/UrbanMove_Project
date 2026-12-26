package com.urbanmove.identity.tasks.ports;

import com.urbanmove.identity.model.AuthenticatedUser;
import com.urbanmove.identity.model.ServiceClient;
import com.urbanmove.identity.model.UserCredential;
import java.time.Duration;

/** Puerto de los access tokens: los casos de uso no saben que son JWT ni qué librería los firma (ADR-16). */
public interface AccessTokens {
    /** Vida del access token: corta, porque no se puede revocar (el logout solo invalida el refresh token). */
    Duration accessTokenTtl();

    String generateToken(UserCredential user);

    /** Token de un servicio: sin datos de persona y válido solo donde los servicios se llaman entre sí. */
    String generateServiceToken(ServiceClient client);

    /** Comprueba firma y caducidad; lanza una excepción si el token no es válido. */
    AuthenticatedUser validate(String token);
}
