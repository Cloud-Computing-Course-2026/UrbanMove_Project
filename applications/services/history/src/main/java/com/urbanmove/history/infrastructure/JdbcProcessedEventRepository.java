package com.urbanmove.history.infrastructure;

import com.urbanmove.history.application.ProcessedEventRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Adaptador JDBC de los eventos procesados por cada proyección. */
@Repository
public class JdbcProcessedEventRepository implements ProcessedEventRepository {
    private final JdbcTemplate jdbc;

    public JdbcProcessedEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean exists(UUID eventId, String projection) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM processed_events WHERE event_id = ? AND projection = ?", Integer.class,
                eventId, projection);
        return count != null && count > 0;
    }

    @Override
    public void record(UUID eventId, String projection, String eventType, Instant processedAt) {
        jdbc.update("INSERT INTO processed_events (event_id, projection, event_type, processed_at) VALUES (?, ?, ?, ?)",
                eventId, projection, eventType, processedAt.atOffset(ZoneOffset.UTC));
    }
}
