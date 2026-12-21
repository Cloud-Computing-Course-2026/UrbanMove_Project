package com.urbanmove.history.infrastructure;

import com.urbanmove.history.application.UserHistoryRepository;
import com.urbanmove.history.domain.ActivityType;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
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

    @Override
    public List<UserHistoryEntry> findByUser(UUID userId, int offset, int limit) {
        // event_id desempata entradas del mismo instante: el orden es estable entre páginas.
        return jdbc.query("""
                SELECT event_id, user_id, activity_type, reference_id, occurred_at
                FROM user_history_entries
                WHERE user_id = ?
                ORDER BY occurred_at DESC, event_id
                LIMIT ? OFFSET ?""", JdbcUserHistoryRepository::toEntry, userId, limit, offset);
    }

    @Override
    public long countByUser(UUID userId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM user_history_entries WHERE user_id = ?", Long.class,
                userId);
        return count == null ? 0 : count;
    }

    private static UserHistoryEntry toEntry(ResultSet row, int rowNumber) throws SQLException {
        return new UserHistoryEntry(
                row.getObject("event_id", UUID.class),
                row.getObject("user_id", UUID.class),
                ActivityType.valueOf(row.getString("activity_type")),
                row.getString("reference_id"),
                row.getObject("occurred_at", OffsetDateTime.class).toInstant());
    }
}
