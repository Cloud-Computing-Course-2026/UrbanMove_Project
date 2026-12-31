package com.urbanmove.reservations.infrastructure.fleet;

import com.urbanmove.reservations.application.ReconcileAssignments;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Lanza el reconciliador cada segundo en cada réplica. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty("reservations.reconciler.enabled")
class ReconciliationJob {
    private static final Logger LOG = LoggerFactory.getLogger(ReconciliationJob.class);
    private static final int MAX_PER_RUN = 50;

    private final ReconcileAssignments reconcile;

    ReconciliationJob(ReconcileAssignments reconcile) {
        this.reconcile = reconcile;
    }

    @Scheduled(fixedDelayString = "${reservations.reconciler.interval}")
    void run() {
        try {
            for (int done = 0; done < MAX_PER_RUN && reconcile.reconcileNext(); done++) {
                // Cada vuelta trata una asignación.
            }
        } catch (RuntimeException failure) {
            LOG.warn("Reconciliación aplazada ({})", failure.getClass().getSimpleName());
        }
    }
}
