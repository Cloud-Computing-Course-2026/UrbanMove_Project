package com.urbanmove.history.application;

import java.time.Instant;
import java.util.UUID;

/** Puerto que recuerda qué eventos ya se aplicaron en cada proyección. */
public interface ProcessedEventRepository {
    boolean exists(UUID eventId, String projection);

    /** Falla si el evento ya estaba registrado para esa proyección (clave primaria duplicada). */
    void record(UUID eventId, String projection, String eventType, Instant processedAt);
}
