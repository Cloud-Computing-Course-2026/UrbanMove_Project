package com.urbanmove.fleet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.GetResponse;
import com.urbanmove.fleet.application.*;
import com.urbanmove.fleet.domain.AssignmentControl;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import com.urbanmove.fleet.infrastructure.RabbitEvents;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "FLEET_TEST_DB_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "RUN_FLEET_RABBIT_TESTS", matches = "true")
class FleetRabbitTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        FleetIntegrationTest.database(registry);
        registry.add("fleet.events.enabled", () -> "false");
    }

    @Autowired FleetOperations fleet;
    @Autowired Handoffs handoffs;
    @Autowired com.urbanmove.fleet.application.Purchases purchases;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired ObjectMapper json;
    @Autowired RabbitTemplate rabbit;
    @Autowired Outbox outbox;
    @Autowired MockMvc mvc;
    private RabbitAdmin admin;
    private final String name = "test.fleet." + UUID.randomUUID();
    private final TopicExchange exchange = new TopicExchange(name);
    private final Queue queue = QueueBuilder.durable(name).deadLetterExchange("")
            .deadLetterRoutingKey(name + ".dlq").build();
    private final Queue dead = new Queue(name + ".dlq");
    private EventRelay relay;

    @BeforeEach
    void prepare() {
        db.execute("TRUNCATE assets CASCADE");
        admin = new RabbitAdmin(rabbit);
        admin.declareExchange(exchange);
        admin.declareQueue(dead);
        admin.declareQueue(queue);
        relay = new EventRelay(outbox, new RabbitEvents.Sender(rabbit, name));
    }

    @AfterEach
    void cleanup() {
        admin.deleteQueue(name);
        admin.deleteQueue(dead.getName());
        admin.deleteExchange(name);
    }

    @Test
    void purchaseIsRoutedSeparatelyAndDeduplicatedByThePilot() throws Exception {
        admin.declareBinding(BindingBuilder.bind(queue).to(exchange).with("urbanmove.fleet.VehiclePurchased.v2"));
        var line = new com.urbanmove.fleet.domain.Purchase.Line(UUID.randomUUID(), VehicleType.BICYCLE, "X", "Y", 500);
        var batch = new com.urbanmove.fleet.domain.Purchase(UUID.randomUUID(), "Supplier",
                java.time.LocalDate.of(2024, 1, 1), "EUR", java.util.List.of(line));
        assertThat(purchases.acquire(batch, "buyer")).isTrue();
        assertThat(relay.sendNext()).isTrue();
        var delivery = rabbit.receive(name, 4000);
        assertThat(delivery).isNotNull();
        var event = json.readTree(delivery.getBody());
        assertThat(event.at("/data/batchId").asText()).isEqualTo(batch.batchId().toString());
        var consumer = new PilotConsumer(db, tx, this::snapshot);
        assertThat(consumer.accept(event)).isTrue();
        assertThat(consumer.accept(event)).isTrue();
        assertThat(consumer.meters.get("fleet.pilot.duplicates").counter().count()).isOne();
        ((com.fasterxml.jackson.databind.node.ObjectNode) event.get("data")).put("batchId", UUID.randomUUID().toString());
        assertThat(consumer.accept(event)).isFalse();
    }

    private void bind() {
        admin.declareBinding(BindingBuilder.bind(queue).to(exchange).with("urbanmove.fleet.*.v1"));
    }

    @Test
    void wildcardPilotReceiptsHandoffsWithoutChangingVehicleProjection() throws Exception {
        bind();
        UUID vehicle = UUID.randomUUID(), op = UUID.randomUUID();
        var binding = new AssignmentControl.Binding(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID());
        fleet.register(vehicle, VehicleType.BICYCLE);
        fleet.claim(op, vehicle, AssignmentControl.RESERVATIONS);
        var subscriber = new PilotConsumer(db, tx, this::snapshot);
        for (int i = 0; i < 2; i++) {
            assertThat(relay.sendNext()).isTrue();
            assertThat(subscriber.accept(json.readTree(rabbit.receive(name, 4000).getBody()))).isTrue();
        }
        var expected = new AssignmentControl.Expected(op, 0);
        handoffs.prepare(op, AssignmentControl.RESERVATIONS, expected, binding);
        handoffs.prepare(op, AssignmentControl.RESERVATIONS, expected, binding);
        assertThat(relay.sendNext()).isTrue();
        assertThat(outbox.claim()).isEmpty();
        var delivery = rabbit.receive(name, 4000);
        assertThat(delivery).isNotNull();
        var event = json.readTree(delivery.getBody());
        assertThat(event.path("type").asText()).isEqualTo("urbanmove.fleet.AssignmentHandoffChanged.v1");
        assertThat(event.path("subject").asText()).isEqualTo(op.toString());
        assertThat(event.path("correlationid").asText()).isEqualTo(binding.handoffId().toString());
        assertThat(subscriber.accept(event)).isTrue();
        assertThat(subscriber.accept(event)).isTrue();
        assertThat(subscriber.meters.get("fleet.pilot.duplicates").counter().count()).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM pilot_projection", Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT status FROM pilot_projection WHERE id=?", String.class, vehicle))
                .isEqualTo("ASSIGNED");
        ((com.fasterxml.jackson.databind.node.ObjectNode) event).put("subject", vehicle.toString());
        assertThat(subscriber.accept(event)).isFalse();
    }

    private JsonNode snapshot(UUID vehicle) {
        try {
            return json.readTree(mvc.perform(get("/api/v1/fleet/vehicles/" + vehicle))
                    .andReturn().getResponse().getContentAsByteArray());
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Test
    void unavailableBrokerAndUnroutableMessageRemainPendingUntilConfirmed() throws Exception {
        fleet.register(UUID.randomUUID(), VehicleType.BICYCLE);
        UUID id = db.queryForObject("SELECT event_id FROM fleet_outbox", UUID.class);
        var offline = new CachingConnectionFactory("127.0.0.1", 1);
        try {
            var failed = new EventRelay(outbox, new RabbitEvents.Sender(new RabbitTemplate(offline), name));
            assertThatThrownBy(failed::sendNext).isInstanceOf(org.springframework.amqp.AmqpException.class);
        } finally {
            offline.destroy();
        }
        assertThat(outbox.claim()).isEmpty();
        db.update("UPDATE fleet_outbox SET available_at=now()");
        assertThatThrownBy(relay::sendNext).isInstanceOf(IllegalStateException.class);
        assertThat(db.queryForObject("SELECT attempts FROM fleet_outbox WHERE sent_at IS NULL", Integer.class))
                .isEqualTo(2);
        bind();
        db.update("UPDATE fleet_outbox SET available_at=now()");
        assertThat(relay.sendNext()).isTrue();
        Message received = rabbit.receive(name, 3000);
        assertThat(received.getMessageProperties().getMessageId()).isEqualTo(id.toString());
        assertThat(json.readTree(received.getBody()).get("id").asText()).isEqualTo(id.toString());
        assertThat(db.queryForObject("SELECT sent_at IS NOT NULL FROM fleet_outbox", Boolean.class)).isTrue();
    }

    @Test
    void lostConfirmationAndConsumerCrashBeforeAckProduceOneEffect() throws Exception {
        bind();
        fleet.register(UUID.randomUUID(), VehicleType.BICYCLE);
        var first = outbox.claim().orElseThrow();
        new RabbitEvents.Sender(rabbit, name).publish(first);
        // Publisher disappears before sent(). A restarted worker takes over.
        db.update("UPDATE fleet_outbox SET available_at=now()");
        assertThat(relay.sendNext()).isTrue();
        PilotConsumer subscriber = new PilotConsumer(db, tx, this::snapshot);
        rabbit.execute(channel -> {
            for (int attempt = 0; attempt < 3; attempt++) {
                GetResponse delivery = channel.basicGet(name, false);
                assertThat(delivery.getProps().getMessageId()).isEqualTo(first.id().toString());
                assertThat(subscriber.accept(json.readTree(delivery.getBody()))).isTrue();
                assertThat(subscriber.meters.get("fleet.pilot.duplicates").counter().count()).isEqualTo(attempt);
                long tag = delivery.getEnvelope().getDeliveryTag();
                if (attempt == 0) channel.basicNack(tag, false, true);
                else channel.basicAck(tag, false);
            }
            return null;
        });
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_pilot_inbox", Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM pilot_projection", Integer.class)).isOne();
    }

    @Test
    void duplicateCounterIgnoresInvalidEventsAndRolledBackTransactions() throws Exception {
        fleet.register(UUID.randomUUID(), VehicleType.BICYCLE);
        var event = json.readTree(outbox.claim().orElseThrow().payload());
        var consumer = new PilotConsumer(db, tx, this::snapshot);
        var counter = consumer.meters.get("fleet.pilot.duplicates").counter();
        assertThat(counter.getId().getTags()).isEmpty();
        assertThat(consumer.accept(event)).isTrue();
        assertThat(consumer.accept(json.createObjectNode())).isFalse();
        tx.executeWithoutResult(status -> {
            assertThat(consumer.accept(event)).isTrue();
            status.setRollbackOnly();
        });
        assertThat(counter.count()).isZero();
        var other = new com.urbanmove.fleet.infrastructure.PilotInbox(db, tx, consumer.meters);
        assertThat(other.accept(event, () -> fail("Duplicate applied twice"))).isTrue();
        assertThat(counter.count()).isOne();
    }

    @Test
    void requestCorrelationSurvivesPersistenceBrokerAndPilotConsumption() throws Exception {
        bind();
        UUID vehicle = UUID.randomUUID();
        var result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/v1/fleet/vehicles/" + vehicle).contentType("application/json")
                .content("{\"vehicleType\":\"BICYCLE\"}")).andReturn().getResponse();
        assertThat(result.getStatus()).isEqualTo(201);
        var trace = UUID.fromString(result.getHeader("X-Correlation-Id"));
        assertThat(db.queryForObject("SELECT request_id FROM fleet_outbox", UUID.class)).isEqualTo(trace);
        assertThat(relay.sendNext()).isTrue();
        var consumer = new PilotConsumer(db, tx, this::snapshot);
        rabbit.execute(channel -> {
            var delivery = channel.basicGet(name, false);
            assertThat(delivery.getProps().getCorrelationId()).isEqualTo(trace.toString());
            assertThat(consumer.accept(json.readTree(delivery.getBody()))).isTrue();
            assertThat(db.queryForObject("SELECT id FROM fleet_pilot_inbox", UUID.class).toString())
                    .isEqualTo(delivery.getProps().getMessageId());
            channel.basicAck(delivery.getEnvelope().getDeliveryTag(), false);
            return null;
        });
    }

    @Test
    void versionGapUsesOwnerSnapshotAndOlderEventsCannotOverwriteIt() throws Exception {
        bind();
        UUID id = UUID.randomUUID(), op = UUID.randomUUID();
        fleet.register(id, VehicleType.SCOOTER);
        fleet.claim(op, id);
        fleet.release(op);
        // Deliver version 1 first. The HTTP snapshot already contains version 2.
        db.update("UPDATE fleet_outbox SET available_at=now()-interval '1 minute' WHERE version=1");
        PilotConsumer subscriber = new PilotConsumer(db, tx, this::snapshot);
        for (int n = 0; n < 3; n++) {
            assertThat(relay.sendNext()).isTrue();
            rabbit.execute(channel -> {
                var delivery = channel.basicGet(name, false);
                assertThat(subscriber.accept(json.readTree(delivery.getBody()))).isTrue();
                channel.basicAck(delivery.getEnvelope().getDeliveryTag(), false);
                return null;
            });
            assertThat(db.queryForObject("SELECT version FROM pilot_projection", Long.class)).isEqualTo(2L);
            assertThat(db.queryForObject("SELECT status FROM pilot_projection", String.class)).isEqualTo("AVAILABLE");
        }
    }

    @Test
    void malformedEventIsDeadLetteredAndCanBeReprocessedAfterRepair() throws Exception {
        bind();
        fleet.register(UUID.randomUUID(), VehicleType.BICYCLE);
        var row = outbox.claim().orElseThrow();
        var sender = new RabbitEvents.Sender(rabbit, name);
        sender.publish(new Outbox.Delivery(row.id(), row.type(), "{}", row.lease(), 1));
        PilotConsumer subscriber = new PilotConsumer(db, tx, this::snapshot);
        rabbit.execute(channel -> {
            var delivery = channel.basicGet(name, false);
            assertThat(subscriber.accept(json.readTree(delivery.getBody()))).isFalse();
            channel.basicReject(delivery.getEnvelope().getDeliveryTag(), false);
            return null;
        });
        var rejected = rabbit.receive(dead.getName(), 3000);
        assertThat(rejected.getMessageProperties().getMessageId()).isEqualTo(row.id().toString());
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_pilot_inbox", Integer.class)).isZero();
        sender.publish(row);
        outbox.sent(row);
        rabbit.execute(channel -> {
            var delivery = channel.basicGet(name, false);
            assertThat(subscriber.accept(json.readTree(delivery.getBody()))).isTrue();
            channel.basicAck(delivery.getEnvelope().getDeliveryTag(), false);
            return null;
        });
        assertThat(db.queryForObject("SELECT id FROM fleet_pilot_inbox", UUID.class)).isEqualTo(row.id());
    }
}
