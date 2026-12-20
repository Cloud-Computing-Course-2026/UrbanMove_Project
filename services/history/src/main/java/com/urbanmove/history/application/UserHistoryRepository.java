package com.urbanmove.history.application;

import com.urbanmove.history.domain.UserHistoryEntry;
import java.time.Instant;

/** Puerto de persistencia del historial de usuario. */
public interface UserHistoryRepository {
    void save(UserHistoryEntry entry, Instant recordedAt);
}
