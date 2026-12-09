package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanmove.identity.io.events.EventTransport;
import com.urbanmove.identity.io.events.OutboxPublisher;
import com.urbanmove.identity.observability.IdentityMetrics;
import com.urbanmove.identity.tasks.IdentityTask;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Fallo simulado del broker: el evento no se pierde, se reintenta con espera y se publica cuando vuelve.
 * El transporte es falso y el reloj fijo, para controlar cuándo toca reintentar.
 */
@SpringBootTest
@ActiveProfiles("test")
class OutboxPublisherTest {

    @Autowired
    private IdentityTask identityTask;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private IdentityMetrics metrics;

    @Test
    void brokerOutageKeepsEventPendingAndRetriesWithBackoffUntilPublished() throws Exception {
        // Aislar el test: lo pendiente de otros tests se da por publicado.
        jdbc.update("UPDATE outbox_events SET published_at = CURRENT_TIMESTAMP WHERE published_at IS NULL");
        identityTask.register("reintento@test.local", "password123");
        UUID eventId = jdbc.queryForObject(
                "SELECT event_id FROM outbox_events WHERE published_at IS NULL", UUID.class);

        // Truncado a milisegundos: la BD guarda microsegundos y el reloj de Windows da 100 ns.
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS).plusSeconds(1);
        List<UUID> sent = new ArrayList<>();
        EventTransport brokerDown = (id, type, payload) -> { throw new IllegalStateException("broker caido"); };
        EventTransport brokerUp = (id, type, payload) -> {
            assertThat(type).isEqualTo("UserRegistered");
            sent.add(id);
        };

        // 1) Broker caído: el evento sigue pendiente, con 1 intento y reintento programado a +1 s.
        publisher(brokerDown, now).publishNext();
        Map<String, Object> row = row(eventId);
        assertThat(row.get("published_at")).isNull();
        assertThat(((Number) row.get("attempts")).intValue()).isEqualTo(1);
        assertThat(row.get("last_error")).isEqualTo("IllegalStateException");
        // Se lee como OffsetDateTime: es el tipo que H2 y PostgreSQL devuelven igual para TIMESTAMP WITH TIME ZONE.
        assertThat(jdbc.queryForObject("SELECT next_attempt_at FROM outbox_events WHERE event_id = ?",
                OffsetDateTime.class, eventId).toInstant()).isEqualTo(now.plusSeconds(1));

        // 2) Antes de que venza la espera no se reintenta, aunque el broker ya funcione.
        publisher(brokerUp, now).publishNext();
        assertThat(sent).isEmpty();

        // 3) Vencida la espera, se publica y se marca como enviado.
        publisher(brokerUp, now.plusSeconds(2)).publishNext();
        assertThat(sent).containsExactly(eventId);
        assertThat(row(eventId).get("published_at")).isNotNull();
    }

    private OutboxPublisher publisher(EventTransport transport, Instant now) {
        return new OutboxPublisher(jdbc, transport, Clock.fixed(now, ZoneOffset.UTC), metrics);
    }

    private Map<String, Object> row(UUID eventId) {
        return jdbc.queryForMap(
                "SELECT published_at, attempts, last_error FROM outbox_events WHERE event_id = ?", eventId);
    }
}
