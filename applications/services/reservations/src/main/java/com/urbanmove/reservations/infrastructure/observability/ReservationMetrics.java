package com.urbanmove.reservations.infrastructure.observability;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Trabajo sin terminar, en /actuator/prometheus:
 * - reservations_assignments{phase}: si crece release_pending, Flota no responde; needs_review pide atención humana.
 * - reservations_outbox_pending: eventos guardados y aún sin publicar.
 */
@Component
public class ReservationMetrics {
    public ReservationMetrics(MeterRegistry registry, JdbcClient jdbc) {
        for (String phase : new String[]{"REQUESTED", "RELEASE_PENDING", "NEEDS_REVIEW"}) {
            Gauge.builder("reservations.assignments", jdbc,
                            db -> count(db, "SELECT COUNT(*) FROM fleet_assignments WHERE phase = '" + phase + "'"))
                    .tag("phase", phase.toLowerCase(java.util.Locale.ROOT)).register(registry);
        }
        Gauge.builder("reservations.outbox.pending", jdbc,
                db -> count(db, "SELECT COUNT(*) FROM reservations_outbox WHERE sent_at IS NULL")).register(registry);
    }

    private static long count(JdbcClient jdbc, String query) {
        return jdbc.sql(query).query(Long.class).single();
    }
}
