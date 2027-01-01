package com.urbanmove.geolocation.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class Membership {
    public record Position(double longitude, double latitude, Instant observedAt) {}
    public interface Area {
        boolean covers(double longitude, double latitude);
    }
    public record Snapshot(Area area, Map<UUID, Position> positions) {}
    public interface Store {
        Optional<Snapshot> activeZone(UUID zone, List<UUID> candidates);
    }
    public static final class Unavailable extends RuntimeException {}

    private final Store store;
    private final Clock clock;
    private final String maxAgeSeconds;

    public Membership(Store store, Clock clock, String maxAgeSeconds) {
        this.store = store;
        this.clock = clock;
        this.maxAgeSeconds = maxAgeSeconds;
    }

    public Optional<List<UUID>> find(UUID zone, List<UUID> candidates) {
        return store.activeZone(zone, candidates).map(snapshot -> {
            Duration maxAge;
            try {
                maxAge = Duration.ofSeconds(Long.parseLong(maxAgeSeconds));
            } catch (NumberFormatException invalid) {
                throw new Unavailable();
            }
            if (maxAge.isZero() || maxAge.isNegative()) throw new Unavailable();
            Instant now = clock.instant();
            return candidates.stream().filter(id -> {
                Position p = snapshot.positions().get(id);
                if (p == null || p.observedAt().isAfter(now)) return false;
                return Duration.between(p.observedAt(), now).compareTo(maxAge) <= 0
                        && snapshot.area().covers(p.longitude(), p.latitude());
            }).toList();
        });
    }
}
