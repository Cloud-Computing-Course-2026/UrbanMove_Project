package com.urbanmove.reservations.infrastructure.events;

import com.urbanmove.reservations.application.EventNotPublishedException;
import com.urbanmove.reservations.application.PublishReservationEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Lanza el publicador cada segundo en cada réplica. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty("reservations.events.enabled")
class EventPublicationJob {
    private static final Logger LOG = LoggerFactory.getLogger(EventPublicationJob.class);
    private static final int MAX_PER_RUN = 50;

    private final PublishReservationEvents publish;

    EventPublicationJob(PublishReservationEvents publish) {
        this.publish = publish;
    }

    @Scheduled(fixedDelayString = "${reservations.events.interval}")
    void run() {
        try {
            for (int done = 0; done < MAX_PER_RUN && publish.publishNext(); done++) {
                // Cada vuelta publica un evento.
            }
        } catch (EventNotPublishedException alreadyLogged) {
            // Ya está registrado y aplazado. La próxima ejecución sigue con los demás.
        } catch (RuntimeException failure) {
            LOG.warn("Publicación aplazada ({})", failure.getClass().getSimpleName());
        }
    }
}
