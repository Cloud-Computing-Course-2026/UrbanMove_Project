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

    public ProfilesMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void eventConsumed(String result) {
        registry.counter("profiles.events.consumed", "result", result).increment();
    }
}
