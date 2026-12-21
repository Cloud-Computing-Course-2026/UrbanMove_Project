package com.urbanmove.profiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.urbanmove.profiles.tasks.ports.ProfileRepository;
import com.urbanmove.profiles.io.events.RabbitTopology;
import com.urbanmove.profiles.tasks.UserRegisteredHandler;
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
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Consumo real desde RabbitMQ (solo con RUN_RABBIT_TESTS=true y un broker en RABBITMQ_HOST/PORT/USER/PASSWORD):
 * un UserRegistered crea el perfil; un mensaje envenenado acaba en la DLQ sin bloquear la cola; un fallo pasajero
 * se reintenta y, si no se resuelve tras 3 reintentos, el mensaje acaba en la DLQ.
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
    @MockitoSpyBean // el manejador real, salvo en los tests que simulan un fallo de la BD
    private UserRegisteredHandler handler;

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

    @Test
    void transientFailureIsRetriedAndProfileIsCreated() throws Exception {
        UUID userId = UUID.randomUUID();
        doThrow(new TransientDataAccessResourceException("BD caída"))
                .doThrow(new TransientDataAccessResourceException("BD caída"))
                .doCallRealMethod()
                .when(handler).handle(any());

        publish(TestEvents.userRegistered(UUID.randomUUID(), userId, "rabbit-retry"));

        waitUntil(() -> profiles.findById(userId).isPresent());
        verify(handler, times(3)).handle(any());
    }

    @Test
    void persistentFailureEndsInDlqAfterThreeRetries() {
        admin.purgeQueue(RabbitTopology.DEAD_LETTER_QUEUE);
        byte[] event = TestEvents.userRegistered(UUID.randomUUID(), UUID.randomUUID(), "rabbit-dlq");
        doThrow(new TransientDataAccessResourceException("BD caída")).when(handler).handle(any());

        publish(event);

        Message dead = rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE, 20_000); // esperas de 1 + 2 + 4 s
        assertThat(dead).isNotNull();
        assertThat(dead.getBody()).isEqualTo(event);
        verify(handler, times(4)).handle(any());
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
