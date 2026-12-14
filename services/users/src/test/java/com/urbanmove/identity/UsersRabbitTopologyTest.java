package com.urbanmove.identity;

import com.urbanmove.identity.io.events.RabbitEvents;
import com.urbanmove.profiles.io.events.RabbitTopology;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class UsersRabbitTopologyTest {
    @Test
    void publisherAndProfileConsumerCanBeEnabledTogether() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RabbitAutoConfiguration.class))
                .withUserConfiguration(RabbitEvents.class, RabbitTopology.class)
                .withPropertyValues("identity.events.enabled=true", "profiles.events.enabled=true",
                        "spring.rabbitmq.dynamic=false")
                .run(context -> assertThat(context).hasNotFailed()
                        .hasBean("eventsExchange").hasBean("profilesEventsExchange")
                        .hasBean("profilesUserRegisteredBinding"));
    }
}
