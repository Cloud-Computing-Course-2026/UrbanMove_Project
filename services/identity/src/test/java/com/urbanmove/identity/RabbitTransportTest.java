package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.identity.io.events.EventTransport;
import com.urbanmove.identity.io.events.OutboxPublisher;
import com.urbanmove.identity.io.events.RabbitEvents;
import com.urbanmove.identity.tasks.IdentityTask;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Envío real a RabbitMQ (solo con RUN_RABBIT_TESTS=true y un broker en RABBITMQ_HOST/PORT/USER/PASSWORD).
 * El publicador periódico se retrasa una hora para invocarlo a mano.
 */
@EnabledIfEnvironmentVariable(named = "RUN_RABBIT_TESTS", matches = "true")
@ActiveProfiles("test")
@SpringBootTest(properties = {"identity.events.enabled=true", "identity.events.initial-delay-ms=3600000"})
class RabbitTransportTest {

    @Autowired
    private AmqpAdmin admin;
    @Autowired
    private RabbitTemplate rabbit;
    @Autowired
    private IdentityTask identityTask;
    @Autowired
    private OutboxPublisher publisher;
    @Autowired
    private EventTransport transport;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    @Test
    void userRegisteredReachesDurableQueueAndUnroutableEventsFail() throws Exception {
        admin.purgeQueue(RabbitEvents.QUEUE);
        jdbc.update("UPDATE outbox_events SET published_at = CURRENT_TIMESTAMP WHERE published_at IS NULL");
        identityTask.register("rabbit@test.local", "password123");
        UUID userId = jdbc.queryForObject("SELECT id FROM users_auth WHERE email = ?", UUID.class, "rabbit@test.local");
        UUID eventId = jdbc.queryForObject("SELECT event_id FROM outbox_events WHERE published_at IS NULL", UUID.class);

        publisher.publishNext();

        Message message = rabbit.receive(RabbitEvents.QUEUE, 10_000);
        assertThat(message).isNotNull();
        assertThat(message.getMessageProperties().getMessageId()).isEqualTo(eventId.toString());
        assertThat(message.getMessageProperties().getReceivedRoutingKey()).isEqualTo("UserRegistered");
        JsonNode event = json.readTree(new String(message.getBody(), StandardCharsets.UTF_8));
        assertThat(event.get("type").asText()).isEqualTo("UserRegistered");
        assertThat(event.get("data").get("userId").asText()).isEqualTo(userId.toString());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE event_id = ? AND published_at IS NOT NULL",
                Long.class, eventId)).isEqualTo(1);

        // Sin ninguna cola enlazada a esa routing key, el broker lo devuelve: no se da por enviado.
        assertThatThrownBy(() -> transport.publish(UUID.randomUUID(), "SinDestino", "{}"))
                .isInstanceOf(IllegalStateException.class);
    }
}
