package com.urbanmove.history.infrastructure.events;

import java.util.Map;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.policy.SimpleRetryPolicy;

/**
 * Topología de RabbitMQ de Historial. La cola es de este consumidor, así que la declara este servicio:
 * cada consumidor tiene su propia cola enlazada al mismo exchange (fan-out), igual que Perfiles.
 * Declarar algo que ya existe no cambia nada.
 *
 * urbanmove.events (topic) --UserRegistered--> urbanmove.history.user-registered
 *     --(rechazado tras los reintentos)--> urbanmove.history.dlx --> urbanmove.history.user-registered.dlq
 *
 * Los tres eventos de Reservas llegan por el mismo exchange a su propia cola, urbanmove.history.reservations, con la
 * misma política de reintentos y su DLQ. Los dos de Viajes, a urbanmove.history.rides. Así un problema con unos no
 * retrasa a los otros.
 */
@Configuration
@ConditionalOnProperty(name = "history.events.enabled", havingValue = "true")
public class RabbitTopology {
    public static final String EVENTS_EXCHANGE = "urbanmove.events";
    public static final String QUEUE = "urbanmove.history.user-registered";
    public static final String DEAD_LETTER_EXCHANGE = "urbanmove.history.dlx";
    public static final String DEAD_LETTER_QUEUE = "urbanmove.history.user-registered.dlq";
    public static final String RESERVATIONS_QUEUE = "urbanmove.history.reservations";
    public static final String RESERVATIONS_DEAD_LETTER_QUEUE = "urbanmove.history.reservations.dlq";
    public static final String RIDES_QUEUE = "urbanmove.history.rides";
    public static final String RIDES_DEAD_LETTER_QUEUE = "urbanmove.history.rides.dlq";
    /** 1 intento + 3 reintentos con espera exponencial 1 s, 2 s, 4 s. */
    static final int MAX_ATTEMPTS = 4;

    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    Queue userRegisteredQueue() {
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(DEAD_LETTER_QUEUE)
                .build();
    }

    // Se llama a los métodos @Bean en vez de recibir parámetros: hay varias Queue y el padre del reactor no compila
    // con -parameters, así que Spring no podría elegir por nombre. Dentro de @Configuration devuelven el mismo bean.
    @Bean
    Binding userRegisteredBinding() {
        return BindingBuilder.bind(userRegisteredQueue()).to(eventsExchange()).with(UserRegisteredReader.TYPE);
    }

    @Bean
    DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);
    }

    @Bean
    Queue deadLetterQueue() {
        return QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
    }

    @Bean
    Binding deadLetterBinding() {
        return BindingBuilder.bind(deadLetterQueue()).to(deadLetterExchange()).with(DEAD_LETTER_QUEUE);
    }

    @Bean
    Queue reservationsQueue() {
        return QueueBuilder.durable(RESERVATIONS_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(RESERVATIONS_DEAD_LETTER_QUEUE)
                .build();
    }

    /** Un enlace por tipo exacto, sin comodines: un evento nuevo de Reservas no llega hasta que se sepa leer. */
    @Bean
    Declarables reservationsBindings() {
        return new Declarables(ReservationEventReader.ACTIVITIES.keySet().stream()
                .map(type -> BindingBuilder.bind(reservationsQueue()).to(eventsExchange()).with(type)).toList());
    }

    @Bean
    Queue reservationsDeadLetterQueue() {
        return QueueBuilder.durable(RESERVATIONS_DEAD_LETTER_QUEUE).build();
    }

    @Bean
    Binding reservationsDeadLetterBinding() {
        return BindingBuilder.bind(reservationsDeadLetterQueue()).to(deadLetterExchange())
                .with(RESERVATIONS_DEAD_LETTER_QUEUE);
    }

    /** Cola propia: urbanmove.rides.events es la de inspección de Viajes, y leer de ella le quitaría mensajes. */
    @Bean
    Queue ridesQueue() {
        return QueueBuilder.durable(RIDES_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(RIDES_DEAD_LETTER_QUEUE)
                .build();
    }

    @Bean
    Declarables ridesBindings() {
        return new Declarables(RideEventReader.ACTIVITIES.keySet().stream()
                .map(type -> BindingBuilder.bind(ridesQueue()).to(eventsExchange()).with(type)).toList());
    }

    @Bean
    Queue ridesDeadLetterQueue() {
        return QueueBuilder.durable(RIDES_DEAD_LETTER_QUEUE).build();
    }

    @Bean
    Binding ridesDeadLetterBinding() {
        return BindingBuilder.bind(ridesDeadLetterQueue()).to(deadLetterExchange()).with(RIDES_DEAD_LETTER_QUEUE);
    }

    /**
     * Un error pasajero (p. ej. la base de datos caída) se reintenta con espera exponencial. Si sigue fallando,
     * o si el mensaje es inválido, se rechaza sin reencolar y RabbitMQ lo mueve a la DLQ: un mensaje envenenado
     * no bloquea la cola.
     */
    @Bean
    SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer, ConnectionFactory connectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setDefaultRequeueRejected(false);
        factory.setAdviceChain(retryInterceptor());
        return factory;
    }

    private MethodInterceptor retryInterceptor() {
        SimpleRetryPolicy policy = new SimpleRetryPolicy(MAX_ATTEMPTS,
                Map.of(InvalidEventException.class, false), true, true);
        return RetryInterceptorBuilder.stateless()
                .retryPolicy(policy)
                .backOffOptions(1000, 2.0, 4000)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build();
    }
}
