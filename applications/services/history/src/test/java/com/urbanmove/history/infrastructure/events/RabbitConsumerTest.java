package com.urbanmove.history.infrastructure.events;

import static com.urbanmove.history.infrastructure.events.ReservationContract.CANCELLED;
import static com.urbanmove.history.infrastructure.events.ReservationContract.EXPIRED;
import static com.urbanmove.history.infrastructure.events.ReservationContract.RESERVED;
import static com.urbanmove.history.infrastructure.events.ReservationContract.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanmove.history.application.RecordUserActivity;
import com.urbanmove.history.infrastructure.web.TestTokens;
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Consumo real desde RabbitMQ (solo con RUN_RABBIT_TESTS=true y un broker en RABBITMQ_HOST/PORT/USER/PASSWORD).
 */
@EnabledIfEnvironmentVariable(named = "RUN_RABBIT_TESTS", matches = "true")
@ActiveProfiles("test")
@SpringBootTest(properties = "history.events.enabled=true")
@AutoConfigureMockMvc
class RabbitConsumerTest {
    @Autowired
    private RabbitTemplate rabbit;
    @Autowired
    private AmqpAdmin admin;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;
    @SpyBean // el caso de uso real, salvo en los tests que simulan un fallo de la base de datos
    private RecordUserActivity recordUserActivity;

    @BeforeEach
    void purgeDeadLetters() {
        admin.purgeQueue(RabbitTopology.DEAD_LETTER_QUEUE);
        admin.purgeQueue(RabbitTopology.RESERVATIONS_DEAD_LETTER_QUEUE);
        admin.purgeQueue(RabbitTopology.RIDES_DEAD_LETTER_QUEUE);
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

    // --- Reservas ---

    @Test
    void reservationsAreInTheHistoryOfTheirUserInTheOrderTheyHappened() throws Exception {
        UUID ana = UUID.randomUUID();
        UUID bruno = UUID.randomUUID();
        UUID cancelled = UUID.randomUUID();
        UUID expired = UUID.randomUUID();
        publish(TestEvents.userRegistered(UUID.randomUUID(), ana, "rabbit-order")); // 2026-12-09
        publish(event(RESERVED, bruno, UUID.randomUUID(), "2026-12-29T10:01:00Z"));
        // Llegan al revés de como ocurrieron.
        publish(event(EXPIRED, ana, expired, "2026-12-29T12:15:00Z"));
        publish(event(RESERVED, ana, expired, "2026-12-29T12:00:00Z"));
        publish(event(CANCELLED, ana, cancelled, "2026-12-29T10:05:00Z"));
        publish(event(RESERVED, ana, cancelled, "2026-12-29T10:00:00Z"));

        waitUntil(() -> entriesOf(ana) == 5 && entriesOf(bruno) == 1);
        JsonNode items = historyOf(ana).path("items");

        assertThat(items.findValuesAsText("activityType")).containsExactly("RESERVATION_EXPIRED", "VEHICLE_RESERVED",
                "RESERVATION_CANCELLED", "VEHICLE_RESERVED", "ACCOUNT_CREATED");
        assertThat(items.findValuesAsText("referenceId")).startsWith(expired.toString(), expired.toString(),
                cancelled.toString(), cancelled.toString());
        assertThat(items.get(0).path("occurredAt").asText()).isEqualTo("2026-12-29T12:15:00Z");
        assertThat(historyOf(bruno).path("totalItems").asInt()).isEqualTo(1);
    }

    @Test
    void aRepeatedReservationEventLeavesASingleEntry() throws Exception {
        UUID userId = UUID.randomUUID();
        ObjectNode event = event(RESERVED, userId, UUID.randomUUID(), "2026-12-29T10:00:00Z");

        publish(event);
        publish(event);

        waitUntil(() -> processedTimes() >= 2);
        // Otro evento posterior por la misma cola: al llegar, la repetición ya ha terminado.
        publish(event(CANCELLED, userId, UUID.randomUUID(), "2026-12-29T10:05:00Z"));
        waitUntil(() -> entriesOf(userId) >= 2);
        assertThat(historyOf(userId).path("items").findValuesAsText("activityType"))
                .containsExactly("RESERVATION_CANCELLED", "VEHICLE_RESERVED");
    }

    @Test
    void invalidAndUnsupportedReservationEventsGoToTheirDlqWithoutRetries() throws Exception {
        UUID userId = UUID.randomUUID();
        ObjectNode withoutUser = event(RESERVED, userId, UUID.randomUUID(), "2026-12-29T10:00:00Z");
        withoutUser.withObject("/data").remove("userId");
        ObjectNode anotherVersion = event(RESERVED, userId, UUID.randomUUID(), "2026-12-29T10:00:00Z")
                .put("dataschema", "urn:urbanmove:reservations:reservation:2.0.0");

        for (ObjectNode invalid : new ObjectNode[] {withoutUser, anotherVersion}) {
            publish(invalid);
            Message dead = rabbit.receive(RabbitTopology.RESERVATIONS_DEAD_LETTER_QUEUE, 10_000);
            assertThat(dead).isNotNull();
            assertThat(ReservationContract.JSON.readTree(dead.getBody())).isEqualTo(invalid);
        }
        verify(recordUserActivity, never()).record(anyString(), any());

        // La cola sigue atendiendo, y la DLQ de Usuarios no recibe nada.
        publish(event(RESERVED, userId, UUID.randomUUID(), "2026-12-29T10:00:00Z"));
        waitUntil(() -> entriesOf(userId) == 1);
        assertThat(rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE)).isNull();
    }

    @Test
    void aReservationEventSurvivesAShortDatabaseFailure() throws Exception {
        UUID userId = UUID.randomUUID();
        doThrow(new TransientDataAccessResourceException("BD caída"))
                .doThrow(new TransientDataAccessResourceException("BD caída"))
                .doCallRealMethod()
                .when(recordUserActivity).record(anyString(), any());

        publish(event(EXPIRED, userId, UUID.randomUUID(), "2026-12-29T10:15:00Z"));

        waitUntil(() -> entriesOf(userId) == 1);
        verify(recordUserActivity, times(3)).record(anyString(), any());
        assertThat(rabbit.receive(RabbitTopology.RESERVATIONS_DEAD_LETTER_QUEUE)).isNull();
    }

    @Test
    void aReservationEventThatKeepsFailingEndsInItsDlqAfterThreeRetries() {
        doThrow(new TransientDataAccessResourceException("BD caída")).when(recordUserActivity).record(anyString(), any());

        publish(event(RESERVED, UUID.randomUUID(), UUID.randomUUID(), "2026-12-29T10:00:00Z"));

        assertThat(rabbit.receive(RabbitTopology.RESERVATIONS_DEAD_LETTER_QUEUE, 20_000)).isNotNull();
        verify(recordUserActivity, times(4)).record(anyString(), any());
    }

    @Test
    void otherEventsOfReservationsDoNotReachTheQueue() throws Exception {
        UUID userId = UUID.randomUUID();
        byte[] event = event(RESERVED, userId, UUID.randomUUID(), "2026-12-29T10:00:00Z").toString()
                .getBytes(StandardCharsets.UTF_8);
        rabbit.send(RabbitTopology.EVENTS_EXCHANGE, "urbanmove.reservations.VehicleReserved.v2",
                MessageBuilder.withBody(event).build());
        publish(event(RESERVED, userId, UUID.randomUUID(), "2026-12-29T11:00:00Z"));

        waitUntil(() -> entriesOf(userId) == 1);
        assertThat(historyOf(userId).at("/items/0/occurredAt").asText()).isEqualTo("2026-12-29T11:00:00Z");
        assertThat(rabbit.receive(RabbitTopology.RESERVATIONS_DEAD_LETTER_QUEUE)).isNull();
    }

    // --- Viajes ---

    @Test
    void aRideIsInTheHistoryOfItsUserEvenIfItsEndArrivesFirst() throws Exception {
        UUID ana = UUID.randomUUID();
        UUID bruno = UUID.randomUUID();
        UUID ride = UUID.randomUUID();
        publish(RideContract.started(bruno, UUID.randomUUID()));
        publish(RideContract.finished(ana, ride));

        waitUntil(() -> entriesOf(ana) == 1);
        JsonNode onlyTheEnd = historyOf(ana).at("/items/0");
        assertThat(onlyTheEnd.path("activityType").asText()).isEqualTo("RIDE_FINISHED");
        assertThat(onlyTheEnd.at("/ride/durationSeconds").asInt()).isEqualTo(61);

        publish(RideContract.started(ana, ride));
        waitUntil(() -> entriesOf(ana) == 2 && entriesOf(bruno) == 1);
        JsonNode items = historyOf(ana).path("items");
        assertThat(items.findValuesAsText("activityType")).containsExactly("RIDE_FINISHED", "RIDE_STARTED");
        assertThat(items.findValuesAsText("referenceId")).containsExactly(ride.toString(), ride.toString());
        // El inicio tardío no cambia lo que ya se sabía del fin.
        assertThat(items.get(0)).isEqualTo(onlyTheEnd);
        assertThat(historyOf(bruno).path("totalItems").asInt()).isEqualTo(1);
    }

    @Test
    void aRepeatedRideEventLeavesASingleEntry() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID ride = UUID.randomUUID();
        ObjectNode started = RideContract.started(userId, ride);

        publish(started);
        publish(started);

        waitUntil(() -> processedTimes() >= 2);
        // Otro evento posterior por la misma cola: al llegar, la repetición ya ha terminado.
        publish(RideContract.finished(userId, ride));
        waitUntil(() -> entriesOf(userId) >= 2);
        assertThat(historyOf(userId).path("items").findValuesAsText("activityType"))
                .containsExactly("RIDE_FINISHED", "RIDE_STARTED");
    }

    @Test
    void anInvalidRideEventGoesToItsDlqWithoutRetriesAndTheQueueGoesOn() throws Exception {
        UUID userId = UUID.randomUUID();
        ObjectNode withoutCost = RideContract.finished(userId, UUID.randomUUID());
        withoutCost.withObject("/data").putNull("preliminaryCost");

        publish(withoutCost);

        Message dead = rabbit.receive(RabbitTopology.RIDES_DEAD_LETTER_QUEUE, 10_000);
        assertThat(dead).isNotNull();
        assertThat(ReservationContract.JSON.readTree(dead.getBody())).isEqualTo(withoutCost);
        verify(recordUserActivity, never()).record(anyString(), any());

        publish(RideContract.finished(userId, UUID.randomUUID()));
        waitUntil(() -> entriesOf(userId) == 1);
        assertThat(rabbit.receive(RabbitTopology.RESERVATIONS_DEAD_LETTER_QUEUE)).isNull();
    }

    @Test
    void aRideEventSurvivesAShortDatabaseFailure() throws Exception {
        UUID userId = UUID.randomUUID();
        doThrow(new TransientDataAccessResourceException("BD caída"))
                .doCallRealMethod()
                .when(recordUserActivity).record(anyString(), any());

        publish(RideContract.finished(userId, UUID.randomUUID()));

        waitUntil(() -> entriesOf(userId) == 1);
        verify(recordUserActivity, times(2)).record(anyString(), any());
        assertThat(rabbit.receive(RabbitTopology.RIDES_DEAD_LETTER_QUEUE)).isNull();
    }

    @Test
    void aRideEventThatKeepsFailingEndsInItsDlqAfterThreeRetries() {
        doThrow(new TransientDataAccessResourceException("BD caída")).when(recordUserActivity).record(anyString(), any());

        publish(RideContract.started(UUID.randomUUID(), UUID.randomUUID()));

        assertThat(rabbit.receive(RabbitTopology.RIDES_DEAD_LETTER_QUEUE, 20_000)).isNotNull();
        verify(recordUserActivity, times(4)).record(anyString(), any());
    }

    private void publish(ObjectNode event) {
        rabbit.send(RabbitTopology.EVENTS_EXCHANGE, event.path("type").asText(),
                MessageBuilder.withBody(event.toString().getBytes(StandardCharsets.UTF_8)).build());
    }

    private JsonNode historyOf(UUID userId) throws Exception {
        return ReservationContract.JSON.readTree(mvc.perform(get("/history/me")
                .header("Authorization", "Bearer " + TestTokens.validFor(userId))).andReturn().getResponse()
                .getContentAsString());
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
