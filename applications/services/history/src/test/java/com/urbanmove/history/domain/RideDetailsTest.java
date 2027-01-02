package com.urbanmove.history.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RideDetailsTest {
    private static final UUID ID = UUID.randomUUID();
    private static final BigDecimal COST = new BigDecimal("0.70");
    private final RideDetails started = RideDetails.started(ID, "BICYCLE", null, ID);

    @Test
    void aStartedRideHasNoDestinationDurationOrCost() {
        assertThat(started).isEqualTo(new RideDetails(ID, "BICYCLE", null, ID, null, null, null, null));
    }

    @Test
    void finishingKeepsTheRideAndAddsItsResult() {
        UUID destination = UUID.randomUUID();

        assertThat(started.finished(destination, 61, COST, "EUR"))
                .isEqualTo(new RideDetails(ID, "BICYCLE", null, ID, destination, 61L, COST, "EUR"));
        assertThat(started.finished(destination, 0, BigDecimal.ZERO, "EUR").durationSeconds()).isZero();
    }

    @Test
    void durationAndCostCannotBeNegative() {
        assertThatIllegalArgumentException().isThrownBy(() -> started.finished(ID, -1, COST, "EUR"));
        assertThatIllegalArgumentException().isThrownBy(() -> started.finished(ID, 1, COST.negate(), "EUR"));
    }

    @Test
    void requiresVehicleOriginAndTheResultOfAFinishedRide() {
        assertThatNullPointerException().isThrownBy(() -> RideDetails.started(null, "BICYCLE", null, ID));
        assertThatNullPointerException().isThrownBy(() -> RideDetails.started(ID, null, null, ID));
        assertThatNullPointerException().isThrownBy(() -> RideDetails.started(ID, "BICYCLE", null, null));
        assertThatNullPointerException().isThrownBy(() -> started.finished(null, 1, COST, "EUR"));
        assertThatNullPointerException().isThrownBy(() -> started.finished(ID, 1, null, "EUR"));
        assertThatNullPointerException().isThrownBy(() -> started.finished(ID, 1, COST, null));
    }
}
