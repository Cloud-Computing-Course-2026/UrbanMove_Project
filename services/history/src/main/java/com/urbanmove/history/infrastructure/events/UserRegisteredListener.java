package com.urbanmove.history.infrastructure.events;

import com.urbanmove.history.application.RecordUserActivity;
import com.urbanmove.history.application.RecordUserActivity.Outcome;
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
@ConditionalOnProperty(name = "history.events.enabled", havingValue = "true")
public class UserRegisteredListener {
    static final String CORRELATION_ID = "correlationId";
    private static final Logger LOG = LoggerFactory.getLogger(UserRegisteredListener.class);

    private final UserRegisteredReader reader;
    private final RecordUserActivity recordUserActivity;

    public UserRegisteredListener(UserRegisteredReader reader, RecordUserActivity recordUserActivity) {
        this.reader = reader;
        this.recordUserActivity = recordUserActivity;
    }

    @RabbitListener(queues = RabbitTopology.QUEUE)
    public void onMessage(Message message) {
        try {
            UserRegisteredReader.ReadEvent event = reader.read(message.getBody());
            // El mismo correlationId que en los logs de Identidad: permite seguir el flujo entre servicios.
            MDC.put(CORRELATION_ID, event.correlationId());
            Outcome outcome = recordUserActivity.record(UserRegisteredReader.TYPE, event.entry());
            LOG.atInfo().addKeyValue("eventId", event.entry().eventId()).addKeyValue("outcome", outcome)
                    .log("event_consumed");
        } catch (InvalidEventException e) {
            LOG.atWarn().addKeyValue("reason", e.getMessage()).log("event_rejected_to_dlq");
            throw e;
        } catch (RuntimeException e) {
            LOG.atWarn().setCause(e).log("event_processing_failed");
            throw e;
        } finally {
            MDC.remove(CORRELATION_ID);
        }
    }
}
