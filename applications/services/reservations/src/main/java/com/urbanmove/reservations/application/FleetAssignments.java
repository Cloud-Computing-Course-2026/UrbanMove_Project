package com.urbanmove.reservations.application;

import java.util.UUID;

/**
 * Puerto hacia Flota, la única que asigna vehículos (ADR-14). Las tres operaciones se pueden repetir y ninguna lanza
 * excepciones por un fallo de red: eso es NO_ANSWER. No se deben llamar con una transacción abierta.
 */
public interface FleetAssignments {
    FleetAnswer claim(UUID operationId, UUID vehicleId);

    FleetAnswer find(UUID operationId);

    /** Un reintento debe llevar la misma etiqueta y la misma clave. */
    FleetAnswer release(UUID operationId, String controlTag, UUID releaseKey);
}
