package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.EventRelay;
import com.urbanmove.fleet.application.Outbox;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "fleet.events.enabled", havingValue = "true")
public class RabbitEvents {
    private static final Logger LOG = LoggerFactory.getLogger(RabbitEvents.class);
    private final EventRelay relay;
    private final io.micrometer.core.instrument.Counter failures;
    private final String exchange;

    public RabbitEvents(Outbox outbox, RabbitTemplate rabbit,
                        io.micrometer.core.instrument.MeterRegistry meters,
                        @Value("${fleet.events.exchange:fleet.events}") String exchange) {
        this.exchange = exchange;
        failures = meters.counter("fleet.outbox.failures");
        this.relay = new EventRelay(outbox, new Sender(rabbit, exchange));
    }

    @Bean
    TopicExchange fleetExchange() { return new TopicExchange(exchange, true, false); }

    @Bean
    @ConditionalOnProperty(name = "fleet.events.pilot-queue", havingValue = "true")
    Declarables pilotSubscription(TopicExchange fleetExchange) {
        Queue queue = QueueBuilder.durable("fleet.pilot").deadLetterExchange("")
                .deadLetterRoutingKey("fleet.pilot.dlq").build();
        return new Declarables(queue, new Queue("fleet.pilot.dlq", true),
                BindingBuilder.bind(queue).to(fleetExchange).with("urbanmove.fleet.*.v1"),
                BindingBuilder.bind(queue).to(fleetExchange).with("urbanmove.fleet.VehiclePurchased.v2"));
    }

    @Bean
    @ConditionalOnProperty(name = {"fleet.events.pilot-queue", "fleet.events.pilot-consumer"}, havingValue = "true")
    PilotListener pilotListener(org.springframework.jdbc.core.JdbcTemplate db,
                                org.springframework.transaction.support.TransactionTemplate tx,
                                io.micrometer.core.instrument.MeterRegistry meters,
                                com.fasterxml.jackson.databind.ObjectMapper json) {
        return new PilotListener(new PilotInbox(db, tx, meters), json);
    }

    @Scheduled(fixedDelayString = "${fleet.events.interval-ms:1000}")
    public void publishBatch() {
        try {
            for (int count = 0; count < 50; count++) {
                if (!relay.sendNext()) break;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            failures.increment();
            LOG.warn("Fleet outbox delivery deferred ({})", failure.getClass().getSimpleName());
        }
    }

    public record Sender(RabbitTemplate rabbit, String exchange) implements Outbox.Transport {
        @Override
        public void publish(Outbox.Delivery delivery) throws Exception {
            Message message = MessageBuilder.withBody(delivery.payload().getBytes(StandardCharsets.UTF_8))
                    .setCorrelationId(delivery.requestId().toString())
                    .setMessageId(delivery.id().toString()).setContentType("application/cloudevents+json")
                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
            // The confirm identifier is per attempt. The public message id never changes.
            CorrelationData confirmation = new CorrelationData(delivery.lease().toString());
            rabbit.send(exchange, delivery.type(), message, confirmation);
            if (!confirmation.getFuture().get(5, TimeUnit.SECONDS).isAck() || confirmation.getReturned() != null) {
                throw new IllegalStateException("Event not confirmed or unroutable");
            }
            LOG.info("fleet.confirmed requestId={} eventId={} attempt={}",
                    delivery.requestId(), delivery.id(), delivery.attempts());
        }
    }
}
