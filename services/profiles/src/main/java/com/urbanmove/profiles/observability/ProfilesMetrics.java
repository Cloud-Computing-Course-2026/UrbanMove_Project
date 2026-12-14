package com.urbanmove.profiles.observability;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Métricas de negocio expuestas en /actuator/prometheus:
 * - profiles_events_consumed_total{result=processed|duplicate|rejected|failed}
 *   (rejected = mensaje inválido enviado a la DLQ; failed = intento fallido que se reintentará)
 */
@Component
public class ProfilesMetrics {
    private final MeterRegistry registry;

    private static final String[] RESULTS = {"processed", "duplicate", "rejected", "failed"};

    /** Se registran a 0 al arrancar: así aparecen en Prometheus aunque aún no haya llegado ningún evento. */
    public ProfilesMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (String result : RESULTS) {
            registry.counter("profiles.events.consumed", "result", result);
        }
    }

    public void eventConsumed(String result) {
        registry.counter("profiles.events.consumed", "result", result).increment();
    }
}
