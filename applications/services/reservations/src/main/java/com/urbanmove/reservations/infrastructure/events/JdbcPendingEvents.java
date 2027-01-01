package com.urbanmove.reservations.infrastructure.events;

import com.urbanmove.reservations.application.PendingEvent;
import com.urbanmove.reservations.application.PendingEvents;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Lee la outbox. Cada sentencia se confirma sola, así que no hay transacción abierta mientras se llama a RabbitMQ.
 * Los plazos usan el reloj de PostgreSQL, el mismo para todas las réplicas.
 */
@Repository
class JdbcPendingEvents implements PendingEvents {
    private final JdbcClient jdbc;

    JdbcPendingEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** SKIP LOCKED hace que dos réplicas simultáneas tomen eventos distintos en lugar de esperarse. */
    @Override
    public Optional<PendingEvent> claimNext(Duration claimTime) {
        return jdbc.sql("""
                WITH next AS (
                    SELECT event_id FROM reservations_outbox
                    WHERE sent_at IS NULL AND available_at <= CURRENT_TIMESTAMP
                    ORDER BY available_at, event_id LIMIT 1 FOR UPDATE SKIP LOCKED)
                UPDATE reservations_outbox o
                SET lease = :lease, attempts = o.attempts + 1,
                    available_at = CURRENT_TIMESTAMP + :seconds * INTERVAL '1 second'
                FROM next WHERE o.event_id = next.event_id
                RETURNING o.event_id, o.payload ->> 'correlationid' AS correlation_id, o.routing_key,
                    o.payload::text AS payload, o.lease, o.attempts""")
                .param("lease", UUID.randomUUID())
                .param("seconds", claimTime.toSeconds())
                .query((row, number) -> new PendingEvent(row.getObject("event_id", UUID.class),
                        UUID.fromString(row.getString("correlation_id")), row.getString("routing_key"),
                        row.getString("payload"), row.getObject("lease", UUID.class), row.getInt("attempts")))
                .optional();
    }

    @Override
    public boolean markSent(PendingEvent event) {
        return jdbc.sql("""
                UPDATE reservations_outbox SET sent_at = CURRENT_TIMESTAMP, lease = NULL
                WHERE event_id = :id AND lease = :lease AND sent_at IS NULL""")
                .param("id", event.id()).param("lease", event.lease()).update() == 1;
    }

    @Override
    public boolean retryAfter(PendingEvent event, Duration delay) {
        return jdbc.sql("""
                UPDATE reservations_outbox
                SET available_at = CURRENT_TIMESTAMP + :seconds * INTERVAL '1 second', lease = NULL
                WHERE event_id = :id AND lease = :lease AND sent_at IS NULL""")
                .param("seconds", delay.toSeconds())
                .param("id", event.id()).param("lease", event.lease()).update() == 1;
    }
}
