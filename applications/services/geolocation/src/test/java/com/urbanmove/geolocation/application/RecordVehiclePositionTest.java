package com.urbanmove.geolocation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.geolocation.application.RecordVehiclePosition.Outcome;
import com.urbanmove.geolocation.domain.InvalidPositionException;
import com.urbanmove.geolocation.domain.VehiclePosition;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Reglas de las posiciones sin Spring, base ni broker. Repetidas y atrasadas se prueban con PostgreSQL. */
class RecordVehiclePositionTest {
    private static final Instant NOW = Instant.parse("2027-01-02T18:00:00Z");
    private final List<VehiclePosition> saved = new ArrayList<>();

    @Test
    void tellsWhetherThePositionWasStored() {
        VehiclePosition position = at(NOW);
        assertThat(recorder(true).record(position)).isEqualTo(Outcome.STORED);
        assertThat(recorder(false).record(position)).isEqualTo(Outcome.IGNORED);
        assertThat(saved).containsExactly(position, position);
    }

    @Test
    void toleratesAMinuteOfClockSkewButNotMore() {
        assertThat(recorder(true).record(at(NOW.plusSeconds(60)))).isEqualTo(Outcome.STORED);
        saved.clear();
        assertThatThrownBy(() -> recorder(true).record(at(NOW.plusMillis(60_001))))
                .isInstanceOf(InvalidPositionException.class);
        assertThat(saved).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"90.1, 0", "-90.1, 0", "0, 180.1", "0, -180.1", "NaN, 0", "0, NaN", "Infinity, 0"})
    void coordinatesOutOfRangeAreInvalid(double latitude, double longitude) {
        assertThatThrownBy(() -> new VehiclePosition(UUID.randomUUID(), latitude, longitude, NOW))
                .isInstanceOf(InvalidPositionException.class);
    }

    @Test
    void theLimitsAreValid() {
        assertThat(new VehiclePosition(UUID.randomUUID(), -90, 180, NOW).longitude()).isEqualTo(180);
        assertThat(new VehiclePosition(UUID.randomUUID(), 90, -180, NOW).latitude()).isEqualTo(90);
    }

    private RecordVehiclePosition recorder(boolean newer) {
        return new RecordVehiclePosition(position -> {
            saved.add(position);
            return newer;
        }, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static VehiclePosition at(Instant observedAt) {
        return new VehiclePosition(UUID.randomUUID(), 28.14, -15.43, observedAt);
    }
}
