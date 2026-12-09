package com.urbanmove.profiles.io.events;

import java.time.Instant;
import java.util.UUID;

public interface ProcessedEventRepository {
    boolean exists(UUID eventId);

    /** @throws org.springframework.dao.DuplicateKeyException si otro consumidor lo registró a la vez */
    void record(UUID eventId, String eventType, Instant processedAt);
}
