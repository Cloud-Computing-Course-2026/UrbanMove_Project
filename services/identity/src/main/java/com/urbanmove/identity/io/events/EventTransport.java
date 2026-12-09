package com.urbanmove.identity.io.events;

import java.util.UUID;

public interface EventTransport {
    /** Vuelve solo cuando el broker confirma que ha aceptado el mensaje; lanza excepción si falla o no es enrutable. */
    void publish(UUID eventId, String type, String payload) throws Exception;
}
