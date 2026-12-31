package com.urbanmove.reservations.domain;

import static com.urbanmove.reservations.domain.AssignmentPhase.ASSIGNED;
import static com.urbanmove.reservations.domain.AssignmentPhase.CLOSED;
import static com.urbanmove.reservations.domain.AssignmentPhase.NEEDS_REVIEW;
import static com.urbanmove.reservations.domain.AssignmentPhase.RELEASE_PENDING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class VehicleAssignmentTest {
    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant LATER = NOW.plusSeconds(5);
    private static final String TAG = "\"assignment-0\"";
    private static final UUID RELEASE_KEY = UUID.randomUUID();

    @Test
    void anAssignedVehicleIsReleasedAndClosedKeepingTheOperation() {
        VehicleAssignment requested = requested();
        VehicleAssignment assigned = requested.assigned(TAG);
        VehicleAssignment releasing = assigned.releaseAt(LATER, RELEASE_KEY);

        assertThat(assigned.phase()).isEqualTo(ASSIGNED);
        assertThat(assigned.nextActionAt()).isNull();
        assertThat(releasing.phase()).isEqualTo(RELEASE_PENDING);
        assertThat(releasing.nextActionAt()).isEqualTo(LATER);
        assertThat(releasing.closed().phase()).isEqualTo(CLOSED);
        assertThat(releasing.closed().operationId()).isEqualTo(requested.operationId());
        assertThat(releasing.closed().version()).isEqualTo(3);
    }

    @Test
    void everyReleaseRetryKeepsTheSameKeyAndTag() {
        VehicleAssignment releasing = requested().assigned(TAG).releaseAt(LATER, RELEASE_KEY);
        VehicleAssignment retried = releasing.retakenUntil(LATER).retakenUntil(LATER.plusSeconds(5));

        assertThat(retried.releaseKey()).isEqualTo(RELEASE_KEY);
        assertThat(retried.controlTag()).isEqualTo(TAG);
        assertThat(retried.releaseAt(LATER, UUID.randomUUID())).isSameAs(retried);
        assertRejected(() -> retried.controlTagFound("\"assignment-1\""));
    }

    @Test
    void withoutAnAnswerFromFleetTheTagIsFoundBeforeReleasing() {
        VehicleAssignment releasing = requested().releaseAt(LATER, RELEASE_KEY);
        VehicleAssignment ready = releasing.controlTagFound(TAG);

        assertThat(releasing.phase()).isEqualTo(RELEASE_PENDING);
        assertThat(releasing.controlTag()).isNull();
        assertThat(ready.controlTag()).isEqualTo(TAG);
        assertThat(ready.releaseKey()).isEqualTo(RELEASE_KEY);
        assertThat(ready.controlTagFound(TAG)).isSameAs(ready);
    }

    @Test
    void retriesRepeatTheSameOperationAndRestartInEachPhase() {
        VehicleAssignment requested = requested();
        VehicleAssignment retried = requested.retakenUntil(LATER);

        assertThat(retried.operationId()).isEqualTo(requested.operationId());
        assertThat(retried.attempts()).isEqualTo(1);
        assertThat(retried.nextActionAt()).isEqualTo(LATER);
        assertThat(retried.releaseAt(LATER, RELEASE_KEY).attempts()).isZero();
    }

    @Test
    void aVehicleStillAssignedCannotBeClosedWithoutReleasingIt() {
        assertRejected(() -> requested().assigned(TAG).closed());
    }

    @Test
    void nothingIsRetriedOnceClosedOrUnderReview() {
        VehicleAssignment underReview = requested().needsReview();

        assertThat(underReview.phase()).isEqualTo(NEEDS_REVIEW);
        assertRejected(() -> underReview.retakenUntil(LATER));
        assertRejected(() -> requested().closed().assigned(TAG));
        assertRejected(() -> requested().closed().releaseAt(LATER, RELEASE_KEY));
    }

    private static void assertRejected(ThrowingCallable change) {
        assertThatThrownBy(change).isInstanceOf(TransitionRejectedException.class);
    }

    private static VehicleAssignment requested() {
        return VehicleAssignment.request(UUID.randomUUID(), UUID.randomUUID(), NOW);
    }
}
