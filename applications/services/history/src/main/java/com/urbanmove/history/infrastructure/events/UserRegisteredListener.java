package com.urbanmove.history.infrastructure.events;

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
class UserRegisteredListener {
    private final UserRegisteredReader reader;
    private final EventConsumer consumer;

    UserRegisteredListener(UserRegisteredReader reader, EventConsumer consumer) {
        this.reader = reader;
        this.consumer = consumer;
    }

    @RabbitListener(queues = RabbitTopology.QUEUE)
    void onMessage(Message message) {
        consumer.consume(message, reader::read);
    }
}
