package com.urbanmove.history.infrastructure.events;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Recibe los eventos de Reservas. El ack, los reintentos y la DLQ funcionan igual que en UserRegisteredListener. */
@Component
@ConditionalOnProperty(name = "history.events.enabled", havingValue = "true")
class ReservationListener {
    private final ReservationEventReader reader;
    private final EventConsumer consumer;

    ReservationListener(ReservationEventReader reader, EventConsumer consumer) {
        this.reader = reader;
        this.consumer = consumer;
    }

    @RabbitListener(queues = RabbitTopology.RESERVATIONS_QUEUE)
    void onMessage(Message message) {
        consumer.consume(message, reader::read);
    }
}
