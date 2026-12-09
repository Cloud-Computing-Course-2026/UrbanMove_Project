package com.urbanmove.identity.io.events;

import com.urbanmove.identity.observability.IdentityMetrics;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Envía los eventos pendientes de la outbox al broker, uno por ciclo y en orden.
 * Entrega "al menos una vez": si cae entre el envío y el UPDATE, el evento se reenvía y el consumidor
 * deduplica por eventId.
 */
@Component
@ConditionalOnProperty(name = "identity.events.enabled", havingValue = "true")
public class OutboxPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(OutboxPublisher.class);
    /** Tope de la espera exponencial entre reintentos. */
    static final long MAX_RETRY_SECONDS = 60;

    private final JdbcTemplate jdbc;
    private final EventTransport transport;
    private final Clock clock;
    private final IdentityMetrics metrics;

    public OutboxPublisher(JdbcTemplate jdbc, EventTransport transport, Clock clock, IdentityMetrics metrics) {
        this.jdbc = jdbc;
        this.transport = transport;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${identity.events.poll-ms:1000}",
            initialDelayString = "${identity.events.initial-delay-ms:1000}")
    @Transactional
    public void publishNext() {
        // FOR UPDATE bloquea la fila: si hay varias instancias del servicio, no envían el mismo evento a la vez.
        List<Pending> pending = jdbc.query("""
                SELECT event_id, event_type, payload, attempts FROM outbox_events
                WHERE published_at IS NULL AND next_attempt_at <= ? ORDER BY sequence_id LIMIT 1 FOR UPDATE
                """, (rs, row) -> new Pending(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getString(3), rs.getInt(4)), Timestamp.from(clock.instant()));
        if (pending.isEmpty()) {
            return;
        }
        Pending event = pending.get(0);
        try {
            transport.publish(event.id(), event.type(), event.payload());
            jdbc.update("UPDATE outbox_events SET published_at = ?, attempts = attempts + 1, last_error = NULL WHERE event_id = ?",
                    Timestamp.from(clock.instant()), event.id());
            metrics.eventPublication("published");
            LOG.atInfo().addKeyValue("eventId", event.id()).addKeyValue("type", event.type()).log("event_published");
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            // Espera exponencial: 1, 2, 4, 8... segundos, con tope de 60.
            long delay = Math.min(MAX_RETRY_SECONDS, 1L << Math.min(event.attempts(), 6));
            jdbc.update("""
                    UPDATE outbox_events SET attempts = attempts + 1, next_attempt_at = ?, last_error = ?
                    WHERE event_id = ?
                    """, Timestamp.from(clock.instant().plusSeconds(delay)), ex.getClass().getSimpleName(), event.id());
            metrics.eventPublication("failed");
            LOG.atWarn().addKeyValue("eventId", event.id()).addKeyValue("retrySeconds", delay)
                    .addKeyValue("error", ex.getClass().getSimpleName()).log("event_pending_retry");
        }
    }

    private record Pending(UUID id, String type, String payload, int attempts) { }
}
