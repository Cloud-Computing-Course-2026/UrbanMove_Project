package com.urbanmove.profiles.io.events;

import com.urbanmove.profiles.tasks.ports.ProcessedEventRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcProcessedEventRepository implements ProcessedEventRepository {
    private final JdbcTemplate jdbc;

    public JdbcProcessedEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean exists(UUID eventId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM processed_events WHERE event_id = ?", Integer.class,
                eventId);
        return count != null && count > 0;
    }

    @Override
    public void record(UUID eventId, String eventType, Instant processedAt) {
        jdbc.update("INSERT INTO processed_events (event_id, event_type, processed_at) VALUES (?, ?, ?)",
                eventId, eventType, processedAt.atOffset(ZoneOffset.UTC));
    }
}
