package com.urbanmove.fleet.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.urbanmove.fleet.domain.Fleet.*;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ZoneSearchTest {
    private final FleetOperations fleet = mock(FleetOperations.class);
    private final UUID zone = UUID.randomUUID();
    private final AtomicLong now = new AtomicLong();
    private final CatalogQuery.Filters available = new CatalogQuery.Filters(null, VehicleType.BICYCLE,
            CatalogQuery.Status.AVAILABLE);
    private final CatalogQuery query = new CatalogQuery(new CatalogQuery.Filters(null, VehicleType.BICYCLE, null), null, 1);
    private final List<Vehicle> rows = IntStream.rangeClosed(1, 101)
            .mapToObj(i -> Vehicle.register(new UUID(0, i), VehicleType.BICYCLE)).toList();

    private ZoneSearch search(ZoneMembership gateway) {
        return new ZoneSearch(fleet, gateway, now::get, Duration.ofSeconds(1));
    }

    private void pages() {
        when(fleet.catalog(new CatalogQuery(available, null, 100)))
                .thenReturn(new CatalogQuery.Page(rows.subList(0, 100), rows.get(99).id()));
        when(fleet.catalog(new CatalogQuery(available, rows.get(99).id(), 100)))
                .thenReturn(new CatalogQuery.Page(rows.subList(100, 101), null));
    }

    @Test
    void cursorUsesLastMatchEvenWhenItPrecedesTheEndOfTheScannedBatch() {
        pages();
        var result = search((z, ids, deadline) -> List.of(ids.get(0))).find(zone, query);
        assertThat(result.items()).containsExactly(rows.get(0));
        assertThat(result.nextAfter()).isEqualTo(rows.get(0).id());
    }

    @Test
    void scansPastAnEmptyIntersectionAndReturnsNullCursorOnExhaustion() {
        pages();
        var result = search((z, ids, deadline) -> ids.size() == 100 ? List.of() : ids).find(zone, query);
        assertThat(result.items()).containsExactly(rows.get(100));
        assertThat(result.nextAfter()).isNull();
    }

    @Test
    void validatesEveryIdEvenBeyondTheLookahead() {
        pages();
        UUID first = rows.get(0).id(), second = rows.get(1).id();
        for (var reply : List.of(List.of(first, first), List.of(second, first),
                List.of(first, second, UUID.randomUUID()))) {
            assertThatThrownBy(() -> search((z, ids, deadline) -> reply).find(zone, query))
                    .isInstanceOfSatisfying(Failure.class, e -> assertThat(e.code()).isEqualTo("ZONE_UNAVAILABLE"));
        }
    }

    @Test
    void laterTimeoutDiscardsEarlierMatches() {
        pages();
        var service = search((z, ids, deadline) -> {
            assertThat(deadline).isEqualTo(1_000_000_000L);
            now.addAndGet(500_000_000L);
            return List.of(ids.get(0));
        });
        assertThatThrownBy(() -> service.find(zone, query))
                .isInstanceOfSatisfying(Failure.class, e -> assertThat(e.code()).isEqualTo("ZONE_UNAVAILABLE"));
    }
}
