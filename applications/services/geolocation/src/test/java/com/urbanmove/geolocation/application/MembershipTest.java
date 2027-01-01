package com.urbanmove.geolocation.application;

import static org.assertj.core.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MembershipTest {
    private final Instant now = Instant.parse("2026-12-01T10:00:00Z");
    private final UUID id = UUID.randomUUID();
    private final UUID zone = UUID.randomUUID();

    private List<UUID> matches(String maxAge, Instant observedAt) {
        var snapshot = new Membership.Snapshot((x, y) -> true,
                Map.of(id, new Membership.Position(0, 0, observedAt)));
        var service = new Membership((z, ids) -> Optional.of(snapshot), Clock.fixed(now, ZoneOffset.UTC), maxAge);
        return service.find(zone, List.of(id)).orElseThrow();
    }

    @Test
    void includesBothEndpointsAndRespectsConfiguredAge() {
        assertThat(matches("120", now)).containsExactly(id);
        assertThat(matches("120", now.minusSeconds(120))).containsExactly(id);
        assertThat(matches("120", now.minusSeconds(120).minusNanos(1))).isEmpty();
        assertThat(matches("120", now.plusNanos(1))).isEmpty();
        assertThat(matches("30", now.minusSeconds(31))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-1", "0", "1.5", "invalid"})
    void invalidPolicyIsNotAnEmptyResult(String policy) {
        assertThatThrownBy(() -> matches(policy, now)).isInstanceOf(Membership.Unavailable.class);
    }
}
