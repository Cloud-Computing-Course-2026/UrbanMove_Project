package com.urbanmove.reservations.infrastructure.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import com.urbanmove.reservations.application.CancelReservation;
import com.urbanmove.reservations.application.CreateReservation;
import com.urbanmove.reservations.application.EventNotPublishedException;
import com.urbanmove.reservations.application.EventTransport;
import com.urbanmove.reservations.application.ExpireReservations;
import com.urbanmove.reservations.application.PendingEvent;
import com.urbanmove.reservations.application.PendingEvents;
import com.urbanmove.reservations.application.PublishReservationEvents;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.ReservationStatus;
import com.urbanmove.reservations.infrastructure.persistence.TestDatabase;
import com.urbanmove.reservations.support.MutableClock;
import com.urbanmove.reservations.support.SimulatedServices;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * De la reserva al mensaje, con PostgreSQL y RabbitMQ reales. Necesita además RUN_RABBIT_TESTS=true y un broker en
 * RABBITMQ_HOST, RABBITMQ_PORT, RABBITMQ_USER y RABBITMQ_PASSWORD. El publicador lo ejecuta cada prueba.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
@EnabledIfEnvironmentVariable(named = "RUN_RABBIT_TESTS", matches = "true")
class EventPublicationTest {
    private static final Instant START = Instant.parse("2027-01-01T10:00:00Z");
    private static final String QUEUE = "urbanmove.reservations.test";
    private static final String BROKER = System.getenv().getOrDefault("RABBITMQ_HOST", "localhost") + ":"
            + System.getenv().getOrDefault("RABBITMQ_PORT", "5672");
    private static final String CLOSED_PORT = "localhost:1";
    private static final SimulatedServices SERVICES = new SimulatedServices();
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    CreateReservation create;
    @Autowired
    CancelReservation cancel;
    @Autowired
    ExpireReservations expire;
    @Autowired
    PublishReservationEvents publish;
    @Autowired
    PendingEvents pending;
    @Autowired
    EventTransport transport;
    @Autowired
    RabbitTemplate rabbit;
    @Autowired
    AmqpAdmin admin;
    @Autowired
    TopicExchange exchange;
    @Autowired
    CachingConnectionFactory connections;
    @Autowired
    MeterRegistry metrics;
    @Autowired
    MutableClock clock;
    @Autowired
    JdbcTemplate jdbc;

    private final UUID user = UUID.randomUUID();

    @TestConfiguration
    static class ControlledTime {
        @Bean
        @Primary
        MutableClock controlledClock() {
            return new MutableClock(START);
        }
    }

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        TestDatabase.configure(registry);
        registry.add("reservations.fleet.url", SERVICES::url);
        registry.add("reservations.identity.url", SERVICES::url);
        registry.add("reservations.identity.client-secret", () -> SimulatedServices.CLIENT_SECRET);
        registry.add("spring.rabbitmq.addresses", () -> BROKER);
        registry.add("spring.rabbitmq.username", () -> System.getenv("RABBITMQ_USER"));
        registry.add("spring.rabbitmq.password", () -> System.getenv("RABBITMQ_PASSWORD"));
    }

    @BeforeEach
    void startClean() {
        jdbc.execute("TRUNCATE reservations CASCADE");
        SERVICES.reset();
        clock.set(START);
        listen();
    }

    @AfterEach
    void removeQueue() {
        brokerReturns();
        admin.deleteQueue(QUEUE);
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    @Test
    void theThreeEventsArriveAsTheyWereSavedAndRespectTheirContract(CapturedOutput output) throws Exception {
        double alreadyPublished = counted("published");
        UUID correlationId = UUID.randomUUID();
        Reservation first = create.create(user, UUID.randomUUID(), UUID.randomUUID(), correlationId).reservation();
        cancel.cancel(first.id(), user);
        reserve();
        clock.advance(Duration.ofMinutes(15));
        assertThat(expire.expireDue().expired()).isEqualTo(1);

        publishAll();

        List<Message> messages = received();
        assertThat(messages).extracting(message -> message.getMessageProperties().getReceivedRoutingKey())
                .containsExactlyInAnyOrder("urbanmove.reservations.VehicleReserved.v1",
                        "urbanmove.reservations.ReservationCancelled.v1",
                        "urbanmove.reservations.VehicleReserved.v1",
                        "urbanmove.reservations.ReservationExpired.v1");
        for (Message message : messages) {
            JsonNode event = JSON.readTree(message.getBody());
            var properties = message.getMessageProperties();
            assertThat(contract().validate(event)).as(event.toString()).isEmpty();
            assertThat(event).isEqualTo(JSON.readTree(jdbc.queryForObject(
                    "SELECT payload::text FROM reservations_outbox WHERE event_id = ?::uuid", String.class,
                    properties.getMessageId())));
            assertThat(properties.getMessageId()).isEqualTo(event.path("id").asText());
            assertThat(properties.getCorrelationId()).isEqualTo(event.path("correlationid").asText());
            assertThat(properties.getReceivedRoutingKey()).isEqualTo(event.path("type").asText());
            assertThat(properties.getContentType()).isEqualTo("application/cloudevents+json");
            assertThat(properties.getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
            assertThat(output).contains("event_published eventId=" + event.path("id").asText());
        }
        assertThat(unsent()).isZero();
        assertThat(counted("published") - alreadyPublished).isEqualTo(4);
        assertThat(output).contains(correlationId.toString()).doesNotContain(user.toString());
    }

    @Test
    void withTheBrokerDownReservationsAreAcceptedAndNoEventIsLost(CapturedOutput output) {
        double alreadyFailed = counted("failed");
        brokerStops();
        Reservation reservation = reserve();
        cancel.cancel(reservation.id(), user);

        assertThatThrownBy(publish::publishNext).isInstanceOf(EventNotPublishedException.class);
        assertThatThrownBy(publish::publishNext).isInstanceOf(EventNotPublishedException.class);

        assertThat(publish.publishNext()).as("los dos esperan su próximo intento").isFalse();
        assertThat(unsent()).isEqualTo(2);
        assertThat(counted("failed") - alreadyFailed).isEqualTo(2);
        assertThat(output).contains("event_not_published", "reason=unavailable").doesNotContain(user.toString());

        List<String> saved = savedIds();
        brokerReturns();
        waitsAreOver();
        publishAll();

        assertThat(ids(received())).containsExactlyInAnyOrderElementsOf(saved);
        assertThat(unsent()).isZero();
    }

    @Test
    void anEventWithoutQueueIsNotMarkedAndIsSentWhenThereIsOne(CapturedOutput output) {
        reserve();
        admin.deleteQueue(QUEUE);

        assertThatThrownBy(publish::publishNext).isInstanceOf(EventNotPublishedException.class).hasMessage("no_queue");

        assertThat(unsent()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT lease IS NULL AND available_at > now() FROM reservations_outbox",
                Boolean.class)).isTrue();
        assertThat(output).doesNotContain(user.toString());

        listen();
        waitsAreOver();
        publishAll();
        assertThat(ids(received())).containsExactlyElementsOf(savedIds());
    }

    @Test
    void twoReplicasShareTheEventsWithoutRepeatingThem() {
        for (int number = 0; number < 30; number++) {
            create.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        }
        CyclicBarrier start = new CyclicBarrier(2);

        List<CompletableFuture<Integer>> replicas = IntStream.range(0, 2)
                .mapToObj(number -> CompletableFuture.supplyAsync(() -> publishTogether(start))).toList();
        List<Integer> published = replicas.stream().map(replica -> replica.orTimeout(60, TimeUnit.SECONDS).join()).toList();

        assertThat(published).allMatch(count -> count > 0);
        assertThat(ids(received())).hasSize(30).containsExactlyInAnyOrderElementsOf(savedIds());
        assertThat(unsent()).isZero();
    }

    /** La reclamación se confirma antes de enviar: otra réplica la ve y ninguna transacción espera a RabbitMQ. */
    @Test
    void whileSendingTheClaimIsSavedAndNoTransactionIsOpen() {
        reserve();
        List<Long> seen = new ArrayList<>();
        EventTransport observed = event -> {
            seen.add(count("SELECT count(*) FROM reservations_outbox WHERE lease IS NOT NULL AND sent_at IS NULL"));
            seen.add(count("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() "
                    + "AND state LIKE 'idle in transaction%'"));
            seen.add((long) pending.claimNext(Duration.ofSeconds(30)).stream().count());
            transport.publish(event);
        };

        new PublishReservationEvents(pending, observed).publishNext();

        assertThat(seen).containsExactly(1L, 0L, 0L);
        assertThat(unsent()).isZero();
    }

    @Test
    void ifAReplicaDiesAfterSendingAnotherOneSendsTheSameEventAgain() {
        reserve();
        PendingEvent interrupted = pending.claimNext(Duration.ofSeconds(30)).orElseThrow();
        transport.publish(interrupted);
        // Cae aquí: RabbitMQ tiene el mensaje, pero sent_at sigue vacío.
        assertThat(publish.publishNext()).as("sigue reclamado").isFalse();

        waitsAreOver();
        PendingEvent retaken = pending.claimNext(Duration.ofSeconds(30)).orElseThrow();

        // Si la primera solo iba lenta, ya no puede cambiar nada.
        assertThat(pending.markSent(interrupted)).isFalse();
        assertThat(pending.retryAfter(interrupted, Duration.ofSeconds(1))).isFalse();
        transport.publish(retaken);
        assertThat(pending.markSent(retaken)).isTrue();

        List<Message> messages = received();
        assertThat(ids(messages)).containsExactly(interrupted.id().toString(), interrupted.id().toString());
        assertThat(messages.get(1).getBody()).isEqualTo(messages.get(0).getBody());
        assertThat(publish.publishNext()).isFalse();
    }

    @Test
    void aReservationThatNeverGotAVehiclePublishesNothing() {
        UUID taken = UUID.randomUUID();
        SERVICES.vehicleTakenByAnotherOperation(taken);
        Reservation rejected = create.create(user, taken, UUID.randomUUID(), UUID.randomUUID()).reservation();
        assertThat(rejected.status()).isEqualTo(ReservationStatus.CANCELLED);
        SERVICES.always(503);
        cancel.cancel(reserve().id(), user);
        reserve();
        clock.advance(Duration.ofMinutes(15));
        assertThat(expire.expireDue().expired()).isEqualTo(1);

        assertThat(publish.publishNext()).isFalse();

        assertThat(received()).isEmpty();
        assertThat(count("SELECT count(*) FROM reservations_outbox")).isZero();
    }

    private Reservation reserve() {
        return create.create(user, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()).reservation();
    }

    private int publishAll() {
        int published = 0;
        while (publish.publishNext()) {
            published++;
        }
        return published;
    }

    private int publishTogether(CyclicBarrier start) {
        try {
            start.await(10, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
        return publishAll();
    }

    private void listen() {
        Queue queue = new Queue(QUEUE, true);
        admin.declareExchange(exchange);
        admin.declareQueue(queue);
        admin.declareBinding(BindingBuilder.bind(queue).to(exchange).with("urbanmove.reservations.#"));
        admin.purgeQueue(QUEUE);
    }

    /** Conexión rechazada, como con el broker parado. El corte real se prueba en e2e/eventos.py. */
    private void brokerStops() {
        connections.setAddresses(CLOSED_PORT);
        connections.resetConnection();
    }

    private void brokerReturns() {
        connections.setAddresses(BROKER);
        connections.resetConnection();
    }

    /** Como si pasaran los segundos de espera o de la reclamación, que mide el reloj de PostgreSQL. */
    private void waitsAreOver() {
        jdbc.update("UPDATE reservations_outbox SET available_at = now() WHERE sent_at IS NULL");
    }

    private List<Message> received() {
        List<Message> messages = new ArrayList<>();
        for (Message next = rabbit.receive(QUEUE); next != null; next = rabbit.receive(QUEUE)) {
            messages.add(next);
        }
        return messages;
    }

    private static List<String> ids(List<Message> messages) {
        return messages.stream().map(message -> message.getMessageProperties().getMessageId()).toList();
    }

    private List<String> savedIds() {
        return jdbc.queryForList("SELECT event_id::text FROM reservations_outbox", String.class);
    }

    private long unsent() {
        return count("SELECT count(*) FROM reservations_outbox WHERE sent_at IS NULL");
    }

    private long count(String query) {
        return jdbc.queryForObject(query, Long.class);
    }

    private double counted(String result) {
        return metrics.get("reservations.events").tag("result", result).counter().count();
    }

    private static JsonSchema contract() throws Exception {
        try (InputStream file = EventPublicationTest.class.getResourceAsStream("/static/reservation.v1.schema.json")) {
            return JsonSchemaFactory.getInstance(VersionFlag.V7).getSchema(JSON.readTree(file),
                    SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build());
        }
    }
}
