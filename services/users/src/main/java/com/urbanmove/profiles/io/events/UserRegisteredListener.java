package com.urbanmove.profiles.io.events;

import com.urbanmove.profiles.model.InvalidEventException;
import com.urbanmove.profiles.model.UserRegisteredEvent;
import com.urbanmove.profiles.observability.CorrelationFilter;
import com.urbanmove.profiles.observability.ProfilesMetrics;
import com.urbanmove.profiles.tasks.UserRegisteredHandler;
import com.urbanmove.profiles.tasks.UserRegisteredHandler.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Recibe UserRegistered de RabbitMQ. El ack se envía al volver de este método, es decir, después del commit:
 * si el servicio cae a mitad, RabbitMQ reentrega el mensaje y la idempotencia evita el duplicado.
 */
@Component
@ConditionalOnProperty(name = "profiles.events.enabled", havingValue = "true")
public class UserRegisteredListener {
    private static final Logger LOG = LoggerFactory.getLogger(UserRegisteredListener.class);

    private final UserRegisteredReader reader;
    private final UserRegisteredHandler handler;
    private final ProfilesMetrics metrics;

    public UserRegisteredListener(UserRegisteredReader reader, UserRegisteredHandler handler, ProfilesMetrics metrics) {
        this.reader = reader;
        this.handler = handler;
        this.metrics = metrics;
    }

    @RabbitListener(queues = RabbitTopology.QUEUE)
    public void onMessage(Message message) {
        try {
            UserRegisteredEvent event = reader.read(message.getBody());
            // El mismo correlationId que en los logs de Identidad: permite seguir el flujo entre servicios.
            MDC.put(CorrelationFilter.MDC_KEY, event.correlationId());
            Outcome outcome = handler.handle(event);
            metrics.eventConsumed(outcome == Outcome.PROCESSED ? "processed" : "duplicate");
            LOG.atInfo().addKeyValue("eventId", event.eventId()).addKeyValue("outcome", outcome).log("event_consumed");
        } catch (InvalidEventException e) {
            metrics.eventConsumed("rejected");
            LOG.atWarn().addKeyValue("reason", e.getMessage()).log("event_rejected_to_dlq");
            throw e;
        } catch (RuntimeException e) {
            metrics.eventConsumed("failed");
            LOG.atWarn().setCause(e).log("event_processing_failed");
            throw e;
        } finally {
            MDC.remove(CorrelationFilter.MDC_KEY);
        }
    }
}
