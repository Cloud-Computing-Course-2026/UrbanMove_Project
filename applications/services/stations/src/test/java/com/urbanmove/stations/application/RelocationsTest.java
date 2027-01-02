package com.urbanmove.stations.application;

import com.urbanmove.stations.domain.Relocation.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;

import static com.urbanmove.stations.domain.Relocation.Action.*;
import static com.urbanmove.stations.domain.Relocation.Kind.*;
import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RelocationsTest {
    private static final Instant NOW = Instant.parse("2026-12-29T12:15:00Z");
    private static final UUID VEHICLE = randomUUID();
    private static final UUID FROM = randomUUID();
    private static final UUID TO = randomUUID();
    private final StationStore store = mock(StationStore.class);
    private final Relocations service = new Relocations(store, Clock.fixed(NOW, ZoneOffset.UTC));

    @ParameterizedTest
    @NullSource
    @MethodSource("malformedIntents")
    void malformedCommandsCannotOpenATransaction(Intent intent) {
        assertThatThrownBy(() -> service.apply(randomUUID(), randomUUID(), intent))
                .isInstanceOfSatisfying(Failure.class, failure -> assertThat(failure.fault).isEqualTo(Fault.MALFORMED));
        verifyNoInteractions(store);
    }

    static Stream<Intent> malformedIntents() {
        return Stream.of(
                new Intent(null, VEHICLE, FROM, TO, null),
                new Intent(PREPARE, null, FROM, TO, null),
                new Intent(PREPARE, VEHICLE, null, TO, null),
                new Intent(PREPARE, VEHICLE, FROM, null, null),
                new Intent(PREPARE, VEHICLE, FROM, TO, randomUUID()),
                new Intent(AUTHORIZE_DEPARTURE, VEHICLE, FROM, TO, null));
    }

    @ParameterizedTest
    @NullSource
    @MethodSource("invalidFacts")
    void incompleteOrFutureObservationsCannotReachStorage(Observation fact) {
        assertThatThrownBy(() -> service.observe(fact))
                .isInstanceOfSatisfying(Failure.class, failure -> assertThat(failure.fault).isEqualTo(Fault.INVALID));
        verifyNoInteractions(store);
    }

    static Stream<Observation> invalidFacts() {
        return Stream.of(
                new Observation(null, VEHICLE, FROM, null, BASELINE, 1, NOW),
                new Observation(randomUUID(), null, FROM, null, BASELINE, 1, NOW),
                new Observation(randomUUID(), VEHICLE, null, null, BASELINE, 1, NOW),
                new Observation(randomUUID(), VEHICLE, FROM, null, null, 1, NOW),
                new Observation(randomUUID(), VEHICLE, FROM, null, BASELINE, 1, null),
                new Observation(randomUUID(), VEHICLE, FROM, null, BASELINE, 1, NOW.plusNanos(1)),
                new Observation(randomUUID(), VEHICLE, FROM, randomUUID(), BASELINE, 1, NOW),
                new Observation(randomUUID(), VEHICLE, FROM, null, DEPARTURE, 2, NOW));
    }
}
