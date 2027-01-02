package com.urbanmove.geolocation.infrastructure.events;

import com.urbanmove.geolocation.domain.InvalidPositionException;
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
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.policy.SimpleRetryPolicy;

/**
 * Cola propia de Geolocalización, con la misma política que Historial. Declarar algo que ya existe no cambia nada.
 *
 * urbanmove.events (topic) --VehiclePositionReported.v1--> urbanmove.geolocation.vehicle-positions
 *     --(inválido o agotados los reintentos)--> urbanmove.geolocation.dlx --> urbanmove.geolocation.vehicle-positions.dlq
 */
@Configuration
@ConditionalOnProperty(name = "geolocation.events.enabled", havingValue = "true")
class RabbitTopology {
    static final String EVENTS_EXCHANGE = "urbanmove.events";
    static final String QUEUE = "urbanmove.geolocation.vehicle-positions";
    static final String DEAD_LETTER_EXCHANGE = "urbanmove.geolocation.dlx";
    static final String DEAD_LETTER_QUEUE = "urbanmove.geolocation.vehicle-positions.dlq";
    /** 1 intento + 3 reintentos con espera exponencial 1 s, 2 s, 4 s. */
    static final int MAX_ATTEMPTS = 4;

    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    Queue positionsQueue() {
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE).deadLetterRoutingKey(DEAD_LETTER_QUEUE).build();
    }

    // Se llama a los métodos @Bean en vez de recibir parámetros: hay dos Queue y el reactor no compila con
    // -parameters, así que Spring no podría elegir por nombre. Dentro de @Configuration devuelven el mismo bean.
    @Bean
    Binding positionsBinding() {
        return BindingBuilder.bind(positionsQueue()).to(eventsExchange()).with(VehiclePositionReader.TYPE);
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

    /** Un fallo pasajero se reintenta. Si sigue, o si el evento es inválido, RabbitMQ lo mueve a la DLQ y la cola avanza. */
    @Bean
    SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer, ConnectionFactory connectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setDefaultRequeueRejected(false);
        factory.setAdviceChain(retryInterceptor());
        return factory;
    }

    private static MethodInterceptor retryInterceptor() {
        SimpleRetryPolicy policy = new SimpleRetryPolicy(MAX_ATTEMPTS,
                Map.of(InvalidEventException.class, false, InvalidPositionException.class, false), true, true);
        return RetryInterceptorBuilder.stateless()
                .retryPolicy(policy)
                .backOffOptions(1000, 2.0, 4000)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build();
    }
}
