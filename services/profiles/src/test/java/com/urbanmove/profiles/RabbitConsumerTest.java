package com.urbanmove.profiles;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanmove.profiles.io.ProfileRepository;
import com.urbanmove.profiles.io.events.RabbitTopology;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Consumo real desde RabbitMQ (solo con RUN_RABBIT_TESTS=true y un broker en RABBITMQ_HOST/PORT/USER/PASSWORD):
 * un UserRegistered crea el perfil; un mensaje envenenado acaba en la DLQ sin bloquear la cola.
 */
@EnabledIfEnvironmentVariable(named = "RUN_RABBIT_TESTS", matches = "true")
@ActiveProfiles("test")
@SpringBootTest(properties = "profiles.events.enabled=true")
class RabbitConsumerTest {

    @Autowired
    private RabbitTemplate rabbit;
    @Autowired
    private AmqpAdmin admin;
    @Autowired
    private ProfileRepository profiles;

    @Test
    void userRegisteredCreatesProfileAndPoisonMessageGoesToDlq() throws Exception {
        admin.purgeQueue(RabbitTopology.DEAD_LETTER_QUEUE);
        UUID userId = UUID.randomUUID();

        publish(TestEvents.userRegistered(UUID.randomUUID(), userId, "rabbit-test"));
        publish("{esto no es json".getBytes(StandardCharsets.UTF_8));

        waitUntil(() -> profiles.findById(userId).isPresent());
        Message dead = rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE, 10_000);
        assertThat(dead).isNotNull();
        assertThat(new String(dead.getBody(), StandardCharsets.UTF_8)).isEqualTo("{esto no es json");
    }

    private void publish(byte[] body) {
        rabbit.send(RabbitTopology.EVENTS_EXCHANGE, "UserRegistered", MessageBuilder.withBody(body).build());
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
        Instant limit = Instant.now().plus(Duration.ofSeconds(10));
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("tiempo de espera agotado").isBefore(limit);
            Thread.sleep(100);
        }
    }
}
