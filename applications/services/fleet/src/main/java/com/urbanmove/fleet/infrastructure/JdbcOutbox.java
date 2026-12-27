package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.Outbox;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcOutbox implements Outbox {
    private final JdbcTemplate jdbc;

    public JdbcOutbox(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public Optional<Delivery> claim() {
        // A single autocommitted statement. Expired claims get a different fencing token.
        return jdbc.query("""
                WITH candidate AS (
                    SELECT event_id FROM fleet_outbox
                    WHERE sent_at IS NULL AND available_at <= CURRENT_TIMESTAMP
                    ORDER BY available_at, event_id LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE fleet_outbox o SET lease = ?, attempts = attempts + 1,
                    available_at = CURRENT_TIMESTAMP + INTERVAL '30 seconds'
                FROM candidate c WHERE o.event_id = c.event_id
                RETURNING o.event_id, routing_key, payload, lease, attempts, request_id
                """, (rs, row) -> new Delivery(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getString(3), rs.getObject(4, UUID.class), rs.getInt(5), rs.getObject(6, UUID.class)), UUID.randomUUID())
                .stream().findFirst();
    }

    @Override
    public void sent(Delivery delivery) {
        jdbc.update("""
                UPDATE fleet_outbox SET sent_at = CURRENT_TIMESTAMP, lease = NULL
                WHERE event_id = ? AND lease = ? AND sent_at IS NULL
                """, delivery.id(), delivery.lease());
    }

    @Override
    public void retry(Delivery delivery, long delayMillis) {
        jdbc.update("""
                UPDATE fleet_outbox SET available_at = CURRENT_TIMESTAMP + ? * INTERVAL '1 millisecond', lease = NULL
                WHERE event_id = ? AND lease = ? AND sent_at IS NULL
                """, delayMillis, delivery.id(), delivery.lease());
    }
}
