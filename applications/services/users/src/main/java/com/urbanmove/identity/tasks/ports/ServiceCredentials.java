package com.urbanmove.identity.tasks.ports;

import com.urbanmove.identity.model.ServiceClient;
import java.util.Optional;

/** Puerto de las credenciales de los servicios: el caso de uso no sabe dónde se guardan (ADR-16). */
public interface ServiceCredentials {
    /** @return el servicio, o vacío si el id no existe o el secreto no es el suyo */
    Optional<ServiceClient> authenticate(String clientId, String clientSecret);
}
