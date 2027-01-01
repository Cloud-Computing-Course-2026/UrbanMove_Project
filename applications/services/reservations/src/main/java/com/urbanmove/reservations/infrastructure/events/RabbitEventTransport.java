package com.urbanmove.reservations.infrastructure.events;

import com.urbanmove.reservations.application.EventNotPublishedException;
import com.urbanmove.reservations.application.EventTransport;
import com.urbanmove.reservations.application.PendingEvent;
import com.urbanmove.reservations.infrastructure.observability.CorrelationFilter;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Publica en RabbitMQ y espera su confirmación. Cuenta los resultados en reservations_events_total{result}.
 * Los registros llevan el evento y la correlación, nunca el contenido: incluye el identificador del usuario.
 */
@Component
class RabbitEventTransport implements EventTransport {
    private static final Logger LOG = LoggerFactory.getLogger(RabbitEventTransport.class);
    private static final String CONTENT_TYPE = "application/cloudevents+json";
    private static final long CONFIRMATION_SECONDS = 5;

    private final RabbitTemplate rabbit;
    private final Counter published;
    private final Counter failed;

    RabbitEventTransport(RabbitTemplate rabbit, MeterRegistry registry) {
        this.rabbit = rabbit;
        published = registry.counter("reservations.events", "result", "published");
        failed = registry.counter("reservations.events", "result", "failed");
    }

    @Override
    public void publish(PendingEvent event) {
        try (var ignored = MDC.putCloseable(CorrelationFilter.CORRELATION_ID, event.correlationId().toString())) {
            try {
                sendAndConfirm(event);
            } catch (EventNotPublishedException failure) {
                failed.increment();
                LOG.warn("event_not_published eventId={} type={} attempt={} reason={}", event.id(), event.routingKey(),
                        event.attempts(), failure.getMessage());
                throw failure;
            }
            published.increment();
            LOG.info("event_published eventId={} type={} attempt={}", event.id(), event.routingKey(), event.attempts());
        }
    }

    private void sendAndConfirm(PendingEvent event) {
        // Identifica este envío, no el evento: así no se confunde con la confirmación de un intento anterior.
        CorrelationData sending = new CorrelationData(event.lease().toString());
        try {
            rabbit.send(RabbitTopology.EXCHANGE, event.routingKey(), message(event), sending);
            if (!sending.getFuture().get(CONFIRMATION_SECONDS, TimeUnit.SECONDS).isAck()) {
                throw new EventNotPublishedException("rejected");
            }
        } catch (TimeoutException noAnswer) {
            throw new EventNotPublishedException("not_confirmed", noAnswer);
        } catch (AmqpException | ExecutionException failure) {
            throw new EventNotPublishedException("unavailable", failure);
        } catch (InterruptedException stopping) {
            Thread.currentThread().interrupt();
            throw new EventNotPublishedException("interrupted", stopping);
        }
        // RabbitMQ también confirma un mensaje sin cola, pero antes lo devuelve.
        if (sending.getReturned() != null) {
            throw new EventNotPublishedException("no_queue");
        }
    }

    private static Message message(PendingEvent event) {
        return MessageBuilder.withBody(event.payload().getBytes(StandardCharsets.UTF_8))
                .setMessageId(event.id().toString())
                .setCorrelationId(event.correlationId().toString())
                .setContentType(CONTENT_TYPE)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
    }
}
