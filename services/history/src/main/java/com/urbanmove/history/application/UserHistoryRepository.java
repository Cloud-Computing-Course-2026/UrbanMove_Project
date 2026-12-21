package com.urbanmove.history.application;

import com.urbanmove.history.domain.UserHistoryEntry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Puerto de persistencia del historial de usuario. */
public interface UserHistoryRepository {
    void save(UserHistoryEntry entry, Instant recordedAt);

    /** Entradas del usuario, de la más reciente a la más antigua según el instante del hecho. */
    List<UserHistoryEntry> findByUser(UUID userId, int offset, int limit);

    long countByUser(UUID userId);
}
