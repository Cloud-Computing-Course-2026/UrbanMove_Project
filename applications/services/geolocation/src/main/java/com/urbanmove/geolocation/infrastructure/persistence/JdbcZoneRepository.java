package com.urbanmove.geolocation.infrastructure.persistence;

import com.urbanmove.geolocation.application.ZoneNameTakenException;
import com.urbanmove.geolocation.application.ZoneRepository;
import com.urbanmove.geolocation.domain.Zone;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** Cada escritura es una sola sentencia, así que es atómica sin abrir una transacción. */
@Repository
class JdbcZoneRepository implements ZoneRepository {
    private static final String COLUMNS = "id, name, active, parking_allowed, geofence::text AS geofence";
    private static final RowMapper<Zone> ZONE = (row, number) -> new Zone(row.getObject("id", UUID.class),
            row.getString("name"), row.getBoolean("active"), row.getBoolean("parking_allowed"), row.getString("geofence"));

    private final JdbcTemplate jdbc;

    JdbcZoneRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Zone> findAll(boolean includeInactive) {
        return jdbc.query("SELECT " + COLUMNS + " FROM zones WHERE active OR ? ORDER BY lower(name), id",
                ZONE, includeInactive);
    }

    @Override
    public Optional<Zone> find(UUID id) {
        return first(jdbc.query("SELECT " + COLUMNS + " FROM zones WHERE id = ?", ZONE, id));
    }

    @Override
    public Zone insert(Zone zone) {
        return uniqueName(() -> jdbc.queryForObject("""
                INSERT INTO zones (id, name, active, parking_allowed, geofence) VALUES (?, ?, ?, ?, ?::jsonb)
                RETURNING\s""" + COLUMNS, ZONE,
                zone.id(), zone.name(), zone.active(), zone.parkingAllowed(), zone.geofence()));
    }

    @Override
    public Optional<Zone> updateDetails(Zone zone) {
        return uniqueName(() -> first(jdbc.query("""
                UPDATE zones SET name = ?, parking_allowed = ?, geofence = ?::jsonb WHERE id = ?
                RETURNING\s""" + COLUMNS, ZONE, zone.name(), zone.parkingAllowed(), zone.geofence(), zone.id())));
    }

    @Override
    public Optional<Zone> updateStatus(UUID id, boolean active) {
        return first(jdbc.query("UPDATE zones SET active = ? WHERE id = ? RETURNING " + COLUMNS, ZONE, active, id));
    }

    /** El índice único decide también cuando dos administradores usan el mismo nombre a la vez. */
    private static <T> T uniqueName(Supplier<T> write) {
        try {
            return write.get();
        } catch (DuplicateKeyException taken) {
            throw new ZoneNameTakenException();
        }
    }

    private static Optional<Zone> first(List<Zone> found) {
        return found.stream().findFirst();
    }
}
