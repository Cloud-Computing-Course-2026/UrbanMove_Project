package com.urbanmove.profiles.io.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.urbanmove.profiles.model.InvalidEventException;
import java.util.concurrent.atomic.AtomicInteger;
import org.aopalliance.aop.Advice;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.dao.TransientDataAccessResourceException;

/**
 * Política de reintentos del listener, sin broker: se toma el interceptor real de RabbitTopology y se le pone
 * detrás un listener que falla. El recorrido completo hasta la DLQ está en RabbitConsumerTest.
 */
class ListenerRetryTest {
    private static final Message MESSAGE = MessageBuilder.withBody(new byte[0]).build();

    private final AtomicInteger attempts = new AtomicInteger();

    @Test
    void transientErrorIsRetriedUntilItSucceeds() {
        RawListener listener = withRetries((channel, message) -> {
            if (attempts.incrementAndGet() < 3) {
                throw new TransientDataAccessResourceException("BD caída");
            }
        });

        listener.invoke(null, MESSAGE);

        assertThat(attempts).hasValue(3);
    }

    @Test
    void persistentErrorIsRejectedWithoutRequeueAfterThreeRetries() {
        RawListener listener = withRetries((channel, message) -> {
            attempts.incrementAndGet();
            throw new TransientDataAccessResourceException("BD caída");
        });

        // Rechazar sin reencolar es lo que hace que RabbitMQ mueva el mensaje a la DLQ.
        assertThatThrownBy(() -> listener.invoke(null, MESSAGE))
                .hasCauseInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(attempts).hasValue(4); // 1 intento + 3 reintentos
    }

    @Test
    void invalidEventIsNotRetried() {
        RawListener listener = withRetries((channel, message) -> {
            attempts.incrementAndGet();
            throw new InvalidEventException("JSON roto");
        });

        assertThatThrownBy(() -> listener.invoke(null, MESSAGE))
                .hasCauseInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(attempts).hasValue(1);
    }

    private static RawListener withRetries(RawListener target) {
        ProxyFactory proxy = new ProxyFactory(target);
        for (Advice advice : new RabbitTopology().rabbitListenerContainerFactory(
                mock(SimpleRabbitListenerContainerFactoryConfigurer.class), mock(ConnectionFactory.class)).getAdviceChain()) {
            proxy.addAdvice(advice);
        }
        return (RawListener) proxy.getProxy();
    }

    /** Misma forma (canal, mensaje) que el método que Spring AMQP envuelve con los reintentos. */
    interface RawListener {
        void invoke(Object channel, Message message);
    }
}
