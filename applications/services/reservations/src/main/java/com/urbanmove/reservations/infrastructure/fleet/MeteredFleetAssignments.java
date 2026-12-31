package com.urbanmove.reservations.infrastructure.fleet;

import com.urbanmove.reservations.application.FleetAnswer;
import com.urbanmove.reservations.application.FleetAssignments;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Locale;
import java.util.UUID;

/** Cuenta las respuestas de Flota: reservations_fleet_calls_total{operation,result}. */
record MeteredFleetAssignments(FleetAssignments fleet, MeterRegistry registry) implements FleetAssignments {
    @Override
    public FleetAnswer claim(UUID operationId, UUID vehicleId) {
        return counted("claim", fleet.claim(operationId, vehicleId));
    }

    @Override
    public FleetAnswer find(UUID operationId) {
        return counted("find", fleet.find(operationId));
    }

    @Override
    public FleetAnswer release(UUID operationId, String controlTag, UUID releaseKey) {
        return counted("release", fleet.release(operationId, controlTag, releaseKey));
    }

    private FleetAnswer counted(String operation, FleetAnswer answer) {
        String result = answer.kind().name().toLowerCase(Locale.ROOT);
        registry.counter("reservations.fleet.calls", "operation", operation, "result", result).increment();
        return answer;
    }
}
