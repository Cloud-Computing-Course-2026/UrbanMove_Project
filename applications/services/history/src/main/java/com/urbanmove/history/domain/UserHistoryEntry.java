package com.urbanmove.history.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Una entrada del historial de un usuario, construida a partir de un evento (ADR-22).
 *
 * @param eventId      identificador del evento de origen: hace la entrada idempotente
 * @param referenceId  operación relacionada (reserva, viaje...); vacía si no hay ninguna
 * @param occurredAt   instante del hecho, no el de llegada: así el orden no depende de la entrega
 * @param ride         datos del viaje; vacío en las actividades que no son de viajes
 */
public record UserHistoryEntry(UUID eventId, UUID userId, ActivityType activityType, String referenceId,
                               Instant occurredAt, RideDetails ride) {
    public UserHistoryEntry {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(activityType, "activityType");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    /** Una actividad que no es de viajes. */
    public UserHistoryEntry(UUID eventId, UUID userId, ActivityType activityType, String referenceId,
                            Instant occurredAt) {
        this(eventId, userId, activityType, referenceId, occurredAt, null);
    }
}
