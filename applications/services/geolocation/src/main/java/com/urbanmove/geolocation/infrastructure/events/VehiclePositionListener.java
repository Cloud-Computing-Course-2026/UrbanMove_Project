package com.urbanmove.geolocation.infrastructure.events;

import com.urbanmove.geolocation.application.RecordVehiclePosition;
import com.urbanmove.geolocation.application.RecordVehiclePosition.Outcome;
import com.urbanmove.geolocation.domain.InvalidPositionException;
import com.urbanmove.geolocation.infrastructure.events.VehiclePositionReader.ReadEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Recibe las posiciones. El ack se envía al volver de este método, cuando ya está guardada: si el servicio cae a
 * mitad, RabbitMQ la reentrega y repetirla no cambia nada.
 */
@Component
@ConditionalOnProperty(name = "geolocation.events.enabled", havingValue = "true")
class VehiclePositionListener {
    private static final String CORRELATION_ID = "correlationId";
    private static final Logger LOG = LoggerFactory.getLogger(VehiclePositionListener.class);

    private final VehiclePositionReader reader;
    private final RecordVehiclePosition recordPosition;

    VehiclePositionListener(VehiclePositionReader reader, RecordVehiclePosition recordPosition) {
        this.reader = reader;
        this.recordPosition = recordPosition;
    }

    @RabbitListener(queues = RabbitTopology.QUEUE)
    void onMessage(Message message) {
        try {
            ReadEvent event = reader.read(message.getBody());
            MDC.put(CORRELATION_ID, event.correlationId());
            Outcome outcome = recordPosition.record(event.position());
            // Sin coordenadas: dónde está cada vehículo no se escribe en los registros.
            LOG.info("event_consumed eventId={} outcome={}", event.id(), outcome);
        } catch (InvalidEventException | InvalidPositionException e) {
            LOG.warn("event_rejected_to_dlq reason={}", e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            LOG.warn("event_processing_failed", e);
            throw e;
        } finally {
            MDC.remove(CORRELATION_ID);
        }
    }
}
