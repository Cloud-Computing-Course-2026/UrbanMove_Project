package com.urbanmove.profiles.model;

import java.time.Instant;
import java.util.UUID;

/** Datos del evento UserRegistered que usa Perfiles. Identidad no envía el email (dato personal). */
public record UserRegisteredEvent(UUID eventId, String correlationId, UUID userId, Role role, Instant registeredAt) {
    /** Tipo del evento en el sobre y routing key en RabbitMQ. */
    public static final String TYPE = "UserRegistered";
}
