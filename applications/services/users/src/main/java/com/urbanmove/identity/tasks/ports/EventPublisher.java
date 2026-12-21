package com.urbanmove.identity.tasks.ports;

import com.urbanmove.identity.model.Role;
import java.time.Instant;
import java.util.UUID;

public interface EventPublisher {
    /**
     * Registra el evento UserRegistered. Debe llamarse dentro de la misma transacción que guarda el usuario:
     * o se guardan los dos, o ninguno. El envío al broker es posterior y asíncrono (outbox).
     * No incluye el email: es un dato personal y los consumidores identifican al usuario por userId.
     */
    void publishUserRegistered(UUID userId, Role role, Instant registeredAt);
}
