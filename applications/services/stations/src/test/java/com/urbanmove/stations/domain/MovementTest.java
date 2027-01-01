package com.urbanmove.stations.domain;

import com.urbanmove.stations.domain.Relocation.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.urbanmove.stations.domain.Relocation.Action.*;
import static com.urbanmove.stations.domain.Relocation.Fault.*;
import static com.urbanmove.stations.domain.Relocation.Kind.*;
import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;

class MovementTest {
    private final UUID order = randomUUID();
    private final UUID preparation = randomUUID();
    private final Station origin = new Station(randomUUID(), 1, 1, 0, 0, true);
    private final Station destination = new Station(randomUUID(), 1, 0, 0, 0, true);
    private final Intent intent = new Intent(PREPARE, randomUUID(), origin.id(), destination.id(), null);
    private final Observation baseline = fact(BASELINE, origin.id(), 1);

    @ParameterizedTest
    @CsvSource({"-1,0", "0,-1", "1,1"})
    void rejectsNegativeBalancesOrOverbooking(int occupied, int held) {
        rejects(CONFLICT, () -> destination.change(occupied, held));
    }

    @ParameterizedTest
    @CsvSource({"false,true", "true,false"})
    void bothStationsMustRemainOperationalUntilDepartureAuthorization(boolean from, boolean to) {
        rejects(CONFLICT, () -> Movement.prepare(order, preparation, intent,
                operational(origin, from), operational(destination, to), baseline));

        Movement reserved = reserve();
        var changed = new Movement(reserved.transfer(), operational(reserved.origin(), from),
                operational(reserved.destination(), to), baseline);
        rejects(CONFLICT, () -> changed.command(AUTHORIZE_DEPARTURE, randomUUID()));
        assertThat(changed.holdsSlot()).isTrue();
        assertThat(changed.command(ABORT_PREPARATION, randomUUID()).destination().held()).isZero();
    }

    @Test
    void prepareRequiresDockingAtTheRequestedOrigin() {
        rejects(INVALID, () -> Movement.prepare(order, preparation, intent, origin, destination,
                fact(BASELINE, destination.id(), 1)));
        rejects(INVALID, () -> Movement.prepare(order, preparation, intent, origin, destination,
                fact(DEPARTURE, origin.id(), 2)));
    }

    @Test
    void departureAndArrivalMustFollowTheRouteInOrder() {
        Movement authorized = reserve().command(AUTHORIZE_DEPARTURE, randomUUID());
        rejects(INVALID, () -> authorized.observe(fact(DEPARTURE, destination.id(), 2)));
        rejects(CONFLICT, () -> authorized.observe(fact(ARRIVAL, destination.id(), 2)));
        rejects(CONFLICT, () -> authorized.observe(baseline));
        Movement away = authorized.observe(fact(DEPARTURE, origin.id(), 2));
        rejects(INVALID, () -> away.observe(fact(ARRIVAL, randomUUID(), 3)));
        assertThat(away.destination().held()).isOne();
        Movement arrived = away.observe(fact(ARRIVAL, destination.id(), 3));
        rejects(INVALID, () -> arrived.command(SETTLE_ORIGIN, randomUUID()));
        assertThat(arrived.destination().occupied()).isOne();
        assertThat(arrived.destination().held()).isZero();
    }

    @Test
    void stoppingRequiresReconciliationAndCannotBeRepeatedWithAnotherCommand() {
        Movement reserved = reserve();
        rejects(CONFLICT, () -> reserved.command(SETTLE_OBSERVED, randomUUID()));
        Movement stopped = reserved.command(STOP_DEPARTURE, randomUUID());
        rejects(CONFLICT, () -> stopped.command(STOP_DEPARTURE, randomUUID()));
        rejects(CONFLICT, () -> stopped.command(ABORT_PREPARATION, randomUUID()));
        Movement settled = stopped.command(SETTLE_OBSERVED, randomUUID());
        rejects(CONFLICT, () -> settled.command(AUTHORIZE_DEPARTURE, randomUUID()));
        assertThat(settled.destination().held()).isZero();
    }

    private Movement reserve() {
        return Movement.prepare(order, preparation, intent, origin, destination, baseline);
    }

    private Observation fact(Kind kind, UUID station, long version) {
        return new Observation(randomUUID(), intent.vehicleId(), station, kind == BASELINE ? null : preparation,
                kind, version, Instant.EPOCH.plusSeconds(version));
    }

    private static Station operational(Station s, boolean enabled) {
        return new Station(s.id(), s.capacity(), s.occupied(), s.held(), s.version() + 1, enabled);
    }

    private static void rejects(Fault fault, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(Failure.class,
                failure -> assertThat(failure.fault).isEqualTo(fault));
    }
}
