package com.urbanmove.geolocation.infrastructure.events;

import static com.urbanmove.geolocation.infrastructure.events.VehiclePositionContract.JSON;
import static com.urbanmove.geolocation.infrastructure.events.VehiclePositionContract.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanmove.geolocation.application.PositionRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.annotation.DirtiesContext;

/** Consumo real con RabbitMQ y PostgreSQL (RUN_RABBIT_TESTS=true y un broker en RABBITMQ_HOST/PORT/USER/PASSWORD). */
@SpringBootTest(properties = {
        "spring.datasource.url=${GEOLOCATION_TEST_DB_URL}",
        "JWT_SECRET=test-only-positions-signing-key-0123456789",
        "JWT_ISSUER=urbanmove-test",
        "geolocation.events.enabled=true"
})
@EnabledIfEnvironmentVariable(named = "RUN_RABBIT_TESTS", matches = "true")
@EnabledIfEnvironmentVariable(named = "GEOLOCATION_TEST_DB_URL", matches = ".+")
@DirtiesContext // deja de escuchar la cola al terminar
class RabbitPositionsTest {
    private static final double HERE = 28.14;
    private static final double THERE = 28.5;

    @Autowired RabbitTemplate rabbit;
    @Autowired AmqpAdmin admin;
    @Autowired JdbcTemplate jdbc;
    @SpyBean PositionRepository positions;

    private final UUID vehicle = UUID.randomUUID();
    private final Instant now = Instant.now();

    @BeforeEach
    @AfterEach
    void clean() {
        admin.purgeQueue(RabbitTopology.DEAD_LETTER_QUEUE);
        jdbc.update("DELETE FROM resource_positions");
    }

    @Test
    void aRepeatedOrLateEventDoesNotChangeThePosition() throws Exception {
        ObjectNode current = event(vehicle, HERE, -15.43, now);
        publish(current);
        publish(current);
        publish(event(vehicle, THERE, -15.43, now.minusSeconds(30)));
        // La cola va en orden: cuando llega este otro vehículo, los anteriores ya se han procesado.
        UUID last = UUID.randomUUID();
        publish(event(last, THERE, -15.43, now));

        waitUntil(() -> latitudes(last).equals(List.of(THERE)));
        verify(positions, times(4)).saveIfNewer(any());
        assertThat(latitudes(vehicle)).containsExactly(HERE);
        assertThat(rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE)).as("no son errores").isNull();
    }

    @Test
    void invalidEventsGoToTheDlqWithoutRetriesOrStoppingTheOthers() throws Exception {
        ObjectNode outOfRange = event(vehicle, 91, -15.43, now);
        ObjectNode future = event(vehicle, THERE, -15.43, now.plusSeconds(600));
        publish(outOfRange);
        publish("{mal".getBytes(StandardCharsets.UTF_8));
        publish(future);
        publish(event(vehicle, HERE, -15.43, now));

        waitUntil(() -> latitudes(vehicle).equals(List.of(HERE)));
        verify(positions, times(1)).saveIfNewer(any()); // solo la válida ha llegado a la base
        assertThat(JSON.readTree(deadLetter())).isEqualTo(outOfRange);
        assertThat(new String(deadLetter(), StandardCharsets.UTF_8)).isEqualTo("{mal");
        assertThat(JSON.readTree(deadLetter())).isEqualTo(future);
    }

    @Test
    void aTemporaryFailureIsRetried() throws Exception {
        doThrow(new TransientDataAccessResourceException("base caída")).doCallRealMethod()
                .when(positions).saveIfNewer(any());
        publish(event(vehicle, HERE, -15.43, now));

        waitUntil(() -> latitudes(vehicle).equals(List.of(HERE)));
        verify(positions, times(2)).saveIfNewer(any());
    }

    @Test
    void aPersistentFailureEndsInTheDlqAfterThreeRetriesAndCanBeReprocessed() throws Exception {
        doThrow(new TransientDataAccessResourceException("base caída"))
                .doThrow(new TransientDataAccessResourceException("base caída"))
                .doThrow(new TransientDataAccessResourceException("base caída"))
                .doThrow(new TransientDataAccessResourceException("base caída"))
                .doCallRealMethod().when(positions).saveIfNewer(any());
        ObjectNode event = event(vehicle, HERE, -15.43, now);
        publish(event);

        byte[] dead = deadLetter(); // esperas de 1 + 2 + 4 s
        assertThat(JSON.readTree(dead)).isEqualTo(event);
        assertThat(mockingDetails(positions).getInvocations()).hasSize(4);
        assertThat(latitudes(vehicle)).isEmpty();

        publish(dead);
        waitUntil(() -> latitudes(vehicle).equals(List.of(HERE)));
    }

    @Test
    void otherEventsDoNotReachTheQueue() throws Exception {
        byte[] body = event(vehicle, THERE, -15.43, now).toString().getBytes(StandardCharsets.UTF_8);
        for (String key : List.of("urbanmove.telemetry.VehiclePositionReported.v2", "UserRegistered")) {
            rabbit.send(RabbitTopology.EVENTS_EXCHANGE, key, MessageBuilder.withBody(body).build());
        }
        UUID last = UUID.randomUUID();
        publish(event(last, HERE, -15.43, now));
        waitUntil(() -> latitudes(last).equals(List.of(HERE)));
        assertThat(latitudes(vehicle)).isEmpty();
        assertThat(rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE)).isNull();
    }

    private byte[] deadLetter() {
        Message dead = rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE, 15_000);
        assertThat(dead).as("mensaje en la DLQ").isNotNull();
        return dead.getBody();
    }

    private void publish(JsonNode event) {
        publish(event.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void publish(byte[] body) {
        rabbit.send(RabbitTopology.EVENTS_EXCHANGE, VehiclePositionReader.TYPE, MessageBuilder.withBody(body).build());
    }

    private List<Double> latitudes(UUID id) {
        return jdbc.queryForList("SELECT latitude FROM resource_positions WHERE vehicle_id = ?", Double.class, id);
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        Instant limit = Instant.now().plus(Duration.ofSeconds(10));
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("tiempo de espera agotado").isBefore(limit);
            Thread.sleep(50);
        }
    }
}
