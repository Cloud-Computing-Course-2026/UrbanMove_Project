package com.urbanmove.identity.io.events;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Transporte RabbitMQ. Solo se activa con IDENTITY_EVENTS_ENABLED=true; si no, los eventos esperan en la outbox
 * y el servicio arranca sin broker.
 */
@Configuration
@ConditionalOnProperty(name = "identity.events.enabled", havingValue = "true")
public class RabbitEvents {
    /** Exchange topic común del equipo; la routing key es el tipo de evento. */
    public static final String EXCHANGE = "urbanmove.events";
    /** Cola durable de inspección (demo). Cada consumidor real (perfiles, ingesta...) declara su propia cola. */
    public static final String QUEUE = "urbanmove.identity.events";

    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    @Bean
    Queue identityEventQueue() {
        return new Queue(QUEUE, true);
    }

    @Bean
    Binding userRegisteredBinding(Queue identityEventQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(identityEventQueue).to(eventsExchange).with(Outbox.USER_REGISTERED);
    }

    @Bean
    EventTransport rabbitTransport(RabbitTemplate template) {
        template.setMandatory(true); // si ninguna cola recibe el mensaje, el broker lo devuelve en vez de tirarlo
        template.setReturnsCallback(returned -> { /* la devolución queda en CorrelationData */ });
        return (UUID id, String type, String payload) -> {
            var properties = new MessageProperties();
            properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            properties.setContentEncoding(StandardCharsets.UTF_8.name());
            properties.setMessageId(id.toString());                       // = eventId, para deduplicar
            properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);   // sobrevive a un reinicio del broker
            var correlation = new CorrelationData(UUID.randomUUID().toString());
            template.send(EXCHANGE, type, new Message(payload.getBytes(StandardCharsets.UTF_8), properties), correlation);
            var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS); // publisher confirm
            if (!confirm.isAck() || correlation.getReturned() != null) {
                throw new IllegalStateException("Broker no confirmó el evento o no hay cola de destino");
            }
        };
    }
}
