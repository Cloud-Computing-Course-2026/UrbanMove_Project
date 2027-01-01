package com.urbanmove.geolocation.infrastructure;

import com.urbanmove.geolocation.application.Membership;
import com.urbanmove.geolocation.application.Membership.Position;
import com.urbanmove.geolocation.application.Membership.Snapshot;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
class JdbcMembershipStore implements Membership.Store {
    private final NamedParameterJdbcTemplate jdbc;

    JdbcMembershipStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<Snapshot> activeZone(UUID zone, List<UUID> candidates) {
        var areas = jdbc.queryForList("SELECT geofence::text FROM zones WHERE id=:id AND active",
                Map.of("id", zone), String.class);
        if (areas.isEmpty()) return Optional.empty();
        GeoFence fence;
        try {
            fence = GeoFence.parse(areas.get(0));
        } catch (IllegalArgumentException invalid) {
            throw new Membership.Unavailable();
        }
        Map<UUID, Position> positions = new HashMap<>();
        if (!candidates.isEmpty()) {
            jdbc.query("""
                    SELECT vehicle_id, longitude, latitude, observed_at
                    FROM resource_positions WHERE vehicle_id IN (:ids)
                    """, Map.of("ids", candidates), (RowCallbackHandler) row -> {
                positions.put(row.getObject("vehicle_id", UUID.class), new Position(
                        row.getDouble("longitude"), row.getDouble("latitude"), row.getTimestamp("observed_at").toInstant()));
            });
        }
        return Optional.of(new Snapshot(fence::covers, positions));
    }
}
