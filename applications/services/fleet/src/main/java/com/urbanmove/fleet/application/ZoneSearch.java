package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.Fleet.Vehicle;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;

public final class ZoneSearch {
    private final FleetOperations fleet;
    private final ZoneMembership membership;
    private final LongSupplier clock;
    private final long budget;

    public ZoneSearch(FleetOperations fleet, ZoneMembership membership, LongSupplier clock, Duration timeout) {
        this.fleet = fleet;
        this.membership = membership;
        this.clock = clock;
        this.budget = timeout.toNanos();
        if (budget <= 0) throw new IllegalArgumentException("Positive zone search timeout required");
    }

    public CatalogQuery.Page find(UUID zone, CatalogQuery query) {
        long deadline = clock.getAsLong() + budget;
        var filters = new CatalogQuery.Filters(query.filters().id(), query.filters().vehicleType(),
                CatalogQuery.Status.AVAILABLE);
        var matches = new ArrayList<Vehicle>();
        UUID after = query.after();
        do {
            checkBudget(deadline);
            // Each catalog read completes before the HTTP call, including the empty-zone probe.
            var batch = fleet.catalog(new CatalogQuery(filters, after, CatalogQuery.MAX_LIMIT));
            checkBudget(deadline);
            var ids = batch.items().stream().map(Vehicle::id).toList();
            var selected = membership.members(zone, ids, deadline);
            checkBudget(deadline);
            if (selected == null || selected.size() > ids.size()) throw unavailable();
            int index = 0;
            for (Vehicle vehicle : batch.items()) {
                if (index < selected.size() && vehicle.id().equals(selected.get(index))) {
                    matches.add(vehicle);
                    index++;
                }
            }
            // Validate the entire reply, even after finding the lookahead item.
            if (index != selected.size()) throw unavailable();
            if (matches.size() > query.limit()) {
                return new CatalogQuery.Page(matches.subList(0, query.limit()), matches.get(query.limit() - 1).id());
            }
            after = batch.nextAfter();
        } while (after != null);
        return new CatalogQuery.Page(matches, null);
    }

    private void checkBudget(long deadline) {
        if (deadline - clock.getAsLong() <= 0) throw unavailable();
    }

    private static Failure unavailable() {
        return new Failure("ZONE_UNAVAILABLE", "Cannot complete zone search");
    }
}
