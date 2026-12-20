package com.urbanmove.history.infrastructure;

import com.urbanmove.history.application.UserHistoryRepository;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Adaptador JDBC del historial de usuario. */
@Repository
public class JdbcUserHistoryRepository implements UserHistoryRepository {
    private final JdbcTemplate jdbc;

    public JdbcUserHistoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(UserHistoryEntry entry, Instant recordedAt) {
        jdbc.update("""
                INSERT INTO user_history_entries
                    (event_id, user_id, activity_type, reference_id, occurred_at, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?)""",
                entry.eventId(), entry.userId(), entry.activityType().name(), entry.referenceId(),
                entry.occurredAt().atOffset(ZoneOffset.UTC), recordedAt.atOffset(ZoneOffset.UTC));
    }
}
