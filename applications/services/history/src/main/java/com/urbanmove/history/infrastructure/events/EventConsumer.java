package com.urbanmove.history.infrastructure.events;

import com.urbanmove.history.application.RecordUserActivity;
import com.urbanmove.history.application.RecordUserActivity.Outcome;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.stereotype.Component;

/** Lo común a todas las colas: leer el evento, guardar su entrada y registrar el resultado. */
@Component
class EventConsumer {
    static final String CORRELATION_ID = "correlationId";
    private static final Logger LOG = LoggerFactory.getLogger(EventConsumer.class);

    private final RecordUserActivity recordUserActivity;

    EventConsumer(RecordUserActivity recordUserActivity) {
        this.recordUserActivity = recordUserActivity;
    }

    void consume(Message message, Function<byte[], ReadEvent> reader) {
        try {
            ReadEvent event = reader.apply(message.getBody());
            // El mismo correlationId que en los registros del productor: permite seguir el flujo entre servicios.
            MDC.put(CORRELATION_ID, event.correlationId());
            Outcome outcome = recordUserActivity.record(event.type(), event.entry());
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
