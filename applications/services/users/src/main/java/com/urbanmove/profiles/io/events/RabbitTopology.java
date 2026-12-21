package com.urbanmove.profiles.io.events;

import com.urbanmove.profiles.model.InvalidEventException;
import java.util.Map;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.policy.SimpleRetryPolicy;

/**
 * Topología de RabbitMQ de Perfiles. La cola es del consumidor, así que la declara este servicio.
 * Declarar algo que ya existe no cambia nada (idempotencia, Gestión de entornos p. 20).
 *
 * urbanmove.events (topic) --UserRegistered--> urbanmove.profiles.user-registered
 *     --(rechazado tras los reintentos)--> urbanmove.profiles.dlx --> urbanmove.profiles.user-registered.dlq
 */
@Configuration
@ConditionalOnProperty(name = "profiles.events.enabled", havingValue = "true")
public class RabbitTopology {
    public static final String EVENTS_EXCHANGE = "urbanmove.events";
    public static final String QUEUE = "urbanmove.profiles.user-registered";
    public static final String DEAD_LETTER_EXCHANGE = "urbanmove.profiles.dlx";
    public static final String DEAD_LETTER_QUEUE = "urbanmove.profiles.user-registered.dlq";
    /** 1 intento + 3 reintentos con espera exponencial 1 s, 2 s, 4 s. */
    static final int MAX_ATTEMPTS = 4;

    @Bean("profilesEventsExchange")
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

    @Bean("profilesUserRegisteredBinding")
    Binding userRegisteredBinding(Queue userRegisteredQueue, @Qualifier("profilesEventsExchange") TopicExchange eventsExchange) {
        return BindingBuilder.bind(userRegisteredQueue).to(eventsExchange).with(UserRegisteredReader.TYPE);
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
    Binding deadLetterBinding(Queue deadLetterQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(DEAD_LETTER_QUEUE);
    }

    /**
     * Fábrica de listeners con reintentos: un error transitorio (p. ej. la BD caída) se reintenta con espera
     * exponencial; si sigue fallando, o si el mensaje es inválido (no se reintenta: fallaría siempre), se rechaza
     * sin reencolar y RabbitMQ lo mueve a la DLQ. Así un mensaje envenenado no bloquea la cola
     * (AWS Academy Cloud Developing, módulo 10: cola de mensajes no entregados con pocos intentos).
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
