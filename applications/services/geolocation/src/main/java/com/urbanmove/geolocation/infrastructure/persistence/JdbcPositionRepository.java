package com.urbanmove.geolocation.infrastructure.persistence;

import com.urbanmove.geolocation.application.PositionRepository;
import com.urbanmove.geolocation.domain.VehiclePosition;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Escribe la tabla que lee la búsqueda por zona de Flota (JdbcMembershipStore). */
@Repository
class JdbcPositionRepository implements PositionRepository {
    private final JdbcTemplate jdbc;

    JdbcPositionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Una sola sentencia: aunque lleguen dos posiciones a la vez, PostgreSQL las ordena y queda la más reciente. */
    @Override
    public boolean saveIfNewer(VehiclePosition position) {
        return jdbc.update("""
                INSERT INTO resource_positions (vehicle_id, latitude, longitude, observed_at) VALUES (?, ?, ?, ?)
                ON CONFLICT (vehicle_id) DO UPDATE SET latitude = EXCLUDED.latitude, longitude = EXCLUDED.longitude,
                    observed_at = EXCLUDED.observed_at
                WHERE resource_positions.observed_at < EXCLUDED.observed_at
                """, position.vehicleId(), position.latitude(), position.longitude(),
                position.observedAt().atOffset(ZoneOffset.UTC)) == 1;
    }
}
