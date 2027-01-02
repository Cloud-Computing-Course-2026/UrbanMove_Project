package com.urbanmove.geolocation.application;

import com.urbanmove.geolocation.domain.InvalidPositionException;
import com.urbanmove.geolocation.domain.VehiclePosition;
import java.time.Clock;
import java.time.Duration;

/** Caso de uso: guardar la posición de un vehículo si es más reciente que la que había. */
public class RecordVehiclePosition {
    /** IGNORED: repetida o atrasada. No es un error. */
    public enum Outcome { STORED, IGNORED }

    /** Diferencia de reloj que se tolera. Una fecha más lejana bloquearía las posiciones reales que vengan después. */
    static final Duration MAX_CLOCK_SKEW = Duration.ofSeconds(60);

    private final PositionRepository positions;
    private final Clock clock;

    public RecordVehiclePosition(PositionRepository positions, Clock clock) {
        this.positions = positions;
        this.clock = clock;
    }

    /** @throws InvalidPositionException si observedAt está en el futuro */
    public Outcome record(VehiclePosition position) {
        if (position.observedAt().isAfter(clock.instant().plus(MAX_CLOCK_SKEW))) {
            throw new InvalidPositionException("observedAt está en el futuro");
        }
        return positions.saveIfNewer(position) ? Outcome.STORED : Outcome.IGNORED;
    }
}
