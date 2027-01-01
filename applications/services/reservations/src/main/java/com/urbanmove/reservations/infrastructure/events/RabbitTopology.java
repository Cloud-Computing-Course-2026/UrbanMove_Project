package com.urbanmove.reservations.infrastructure.events;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Solo el exchange común del equipo. Se declara al conectar, y si ya existe no cambia nada. Cada consumidor declara
 * su propia cola.
 */
@Configuration(proxyBeanMethods = false)
class RabbitTopology {
    static final String EXCHANGE = "urbanmove.events";

    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }
}
