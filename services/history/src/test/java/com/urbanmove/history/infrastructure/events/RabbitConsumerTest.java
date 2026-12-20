package com.urbanmove.history.infrastructure.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.urbanmove.history.application.RecordUserActivity;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Consumo real desde RabbitMQ (solo con RUN_RABBIT_TESTS=true y un broker en RABBITMQ_HOST/PORT/USER/PASSWORD).
 */
@EnabledIfEnvironmentVariable(named = "RUN_RABBIT_TESTS", matches = "true")
@ActiveProfiles("test")
@SpringBootTest(properties = "history.events.enabled=true")
class RabbitConsumerTest {
    @Autowired
    private RabbitTemplate rabbit;
    @Autowired
    private AmqpAdmin admin;
    @Autowired
    private JdbcTemplate jdbc;
    @SpyBean // el caso de uso real, salvo en los tests que simulan un fallo de la base de datos
    private RecordUserActivity recordUserActivity;

    @BeforeEach
    void purgeDeadLetters() {
        admin.purgeQueue(RabbitTopology.DEAD_LETTER_QUEUE);
    }

    @Test
    void userRegisteredIsRecordedAndAPoisonMessageGoesToTheDlq() throws Exception {
        UUID userId = UUID.randomUUID();

        publish(TestEvents.userRegistered(UUID.randomUUID(), userId, "rabbit-test"));
        publish("{esto no es json".getBytes(StandardCharsets.UTF_8));

        waitUntil(() -> entriesOf(userId) == 1);
        Message dead = rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE, 10_000);
        assertThat(dead).isNotNull();
        assertThat(new String(dead.getBody(), StandardCharsets.UTF_8)).isEqualTo("{esto no es json");
    }

    @Test
    void aRedeliveredMessageLeavesASingleEntry() throws Exception {
        UUID userId = UUID.randomUUID();
        byte[] event = TestEvents.userRegistered(UUID.randomUUID(), userId, "rabbit-redelivery");

        publish(event);
        publish(event);

        waitUntil(() -> processedTimes() >= 2);
        assertThat(entriesOf(userId)).isEqualTo(1);
    }

    @Test
    void aTransientFailureIsRetried() throws Exception {
        UUID userId = UUID.randomUUID();
        doThrow(new TransientDataAccessResourceException("BD caída"))
                .doCallRealMethod()
                .when(recordUserActivity).record(anyString(), any());

        publish(TestEvents.userRegistered(UUID.randomUUID(), userId, "rabbit-retry"));

        waitUntil(() -> entriesOf(userId) == 1);
        verify(recordUserActivity, times(2)).record(anyString(), any());
    }

    @Test
    void aPersistentFailureEndsInTheDlqAfterThreeRetries() {
        byte[] event = TestEvents.userRegistered(UUID.randomUUID(), UUID.randomUUID(), "rabbit-dlq");
        doThrow(new TransientDataAccessResourceException("BD caída")).when(recordUserActivity).record(anyString(), any());

        publish(event);

        Message dead = rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE, 20_000); // esperas de 1 + 2 + 4 s
        assertThat(dead).isNotNull();
        assertThat(dead.getBody()).isEqualTo(event);
        verify(recordUserActivity, times(4)).record(anyString(), any());
    }

    private void publish(byte[] body) {
        rabbit.send(RabbitTopology.EVENTS_EXCHANGE, UserRegisteredReader.TYPE, MessageBuilder.withBody(body).build());
    }

    private int entriesOf(UUID userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM user_history_entries WHERE user_id = ?", Integer.class, userId);
    }

    private int processedTimes() {
        return org.mockito.Mockito.mockingDetails(recordUserActivity).getInvocations().size();
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        Instant limit = Instant.now().plus(Duration.ofSeconds(10));
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("tiempo de espera agotado").isBefore(limit);
            Thread.sleep(100);
        }
    }
}
