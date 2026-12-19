package com.urbanmove.profiles.tasks.ports;

import java.time.Instant;
import java.util.UUID;

public interface ProcessedEventRepository {
    boolean exists(UUID eventId);

    /** Falla (clave primaria duplicada) si otro consumidor lo registró a la vez: la transacción se deshace. */
    void record(UUID eventId, String eventType, Instant processedAt);
}
