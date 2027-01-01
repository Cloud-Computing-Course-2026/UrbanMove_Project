package com.urbanmove.reservations.infrastructure.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanmove.reservations.application.FleetAnswer.Kind;
import com.urbanmove.reservations.application.FleetAssignments;
import com.urbanmove.reservations.infrastructure.persistence.TestDatabase;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Arranque como en producción: con las tareas en marcha, pero sin Flota, sin credenciales y sin RabbitMQ. */
@SpringBootTest(properties = {"reservations.fleet.url=", "reservations.identity.url=", "reservations.identity.client-secret=",
        "spring.rabbitmq.port=1"})
@DirtiesContext // Para las tareas, que si no seguirían actuando durante las demás pruebas.
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class ServiceStartupTest {
    @Autowired
    ScheduledAnnotationBeanPostProcessor scheduler;
    @Autowired
    FleetAssignments fleet;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        TestDatabase.configure(registry);
        registry.add("reservations.reconciler.enabled", () -> true);
        registry.add("reservations.events.enabled", () -> true);
    }

    @Test
    void startsWithBothTasksRunningEverySecondWithoutFleetOrRabbitMq() {
        assertThat(scheduler.getScheduledTasks()).hasSize(2).allSatisfy(scheduled ->
                assertThat(((FixedDelayTask) scheduled.getTask()).getIntervalDuration()).isEqualTo(Duration.ofSeconds(1)));
        assertThat(fleet.claim(UUID.randomUUID(), UUID.randomUUID()).kind()).isEqualTo(Kind.NO_ANSWER);
    }
}
