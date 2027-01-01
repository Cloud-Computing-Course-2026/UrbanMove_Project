package com.urbanmove.stations.infrastructure;

import com.urbanmove.stations.application.StationStore;
import com.urbanmove.stations.domain.Relocation.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class JdbcStationStore implements StationStore {
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;

    public JdbcStationStore(JdbcTemplate db, TransactionTemplate transactions) {
        this.db = db;
        this.transactions = transactions;
    }

    @Override
    public <T> T transact(UUID operationId, UUID vehicleId, UUID orderId, Supplier<T> work) {
        return transactions.execute(status -> {
            // Serialize even first writes where no row exists yet. Lock keys in a
            // common order. Collisions only serialize unrelated transactions.
            Stream.of(operationId, vehicleId, orderId).filter(Objects::nonNull)
                    .mapToLong(id -> id.getMostSignificantBits() ^ Long.rotateLeft(id.getLeastSignificantBits(), 17))
                    .distinct().sorted().forEach(key ->
                            db.queryForObject("SELECT pg_advisory_xact_lock(?)", Object.class, key));
            return work.get();
        });
    }

    @Override
    public void lockStations(UUID first, UUID second) {
        db.queryForList("SELECT id FROM stations WHERE id IN (?, ?) ORDER BY id FOR UPDATE",
                UUID.class, first, second);
    }

    @Override
    public Station station(UUID id) {
        return one("SELECT * FROM stations WHERE id = ?", (rs, row) -> new Station(
                id, rs.getInt("capacity"), rs.getInt("occupied"), rs.getInt("held"),
                rs.getLong("version"), rs.getBoolean("operational")), id);
    }

    @Override
    public void save(Station station) {
        db.update("UPDATE stations SET occupied = ?, held = ?, version = ? WHERE id = ?",
                station.occupied(), station.held(), station.version(), station.id());
    }

    @Override
    public int dockedCount(UUID stationId) {
        return db.queryForObject("""
                SELECT count(*) FROM station_observations o
                WHERE o.station_id = ? AND o.kind <> 'DEPARTURE'
                  AND NOT EXISTS (SELECT 1 FROM station_observations newer
                                  WHERE newer.vehicle_id = o.vehicle_id AND newer.version > o.version)
                """, Integer.class, stationId);
    }

    @Override
    public Transfer byOrder(UUID orderId) {
        return one("SELECT * FROM station_transfers WHERE order_id = ?", this::transfer, orderId);
    }

    @Override
    public Transfer active(UUID vehicleId) {
        return one("""
                SELECT * FROM station_transfers
                WHERE vehicle_id = ? AND phase NOT IN ('ABORTED', 'SETTLED')
                """, this::transfer, vehicleId);
    }

    @Override
    public void save(Transfer t) {
        db.update("""
                INSERT INTO station_transfers (order_id, preparation_id, vehicle_id,
                    origin_station_id, destination_station_id, phase, latest_evidence_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (order_id) DO UPDATE SET
                    preparation_id = excluded.preparation_id, vehicle_id = excluded.vehicle_id,
                    origin_station_id = excluded.origin_station_id, destination_station_id = excluded.destination_station_id,
                    phase = excluded.phase, latest_evidence_id = excluded.latest_evidence_id
                """, t.orderId(), t.preparationId(), t.vehicleId(), t.originStationId(),
                t.destinationStationId(), t.phase().name(), t.latestEvidenceId());
    }

    @Override
    public Receipt receipt(UUID evidenceId) {
        return one("SELECT * FROM station_receipts WHERE evidence_id = ?",
                (rs, row) -> receipt(rs), evidenceId);
    }

    @Override
    public Evidence evidence(UUID orderId, UUID evidenceId) {
        return one("""
                SELECT r.*, t.latest_evidence_id = r.evidence_id AS is_current
                FROM station_receipts r JOIN station_transfers t USING (order_id)
                WHERE r.order_id = ? AND r.evidence_id = ?
                """, (rs, row) -> new Evidence(rs.getBoolean("is_current"), receipt(rs)), orderId, evidenceId);
    }

    @Override
    public void insert(Receipt r) {
        db.update("""
                INSERT INTO station_receipts (order_id, evidence_id, preparation_id, action, vehicle_id,
                    origin_station_id, destination_station_id, station_id, station_version, destination_version,
                    destination_held, observed_at, issued_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, r.orderId(), r.evidenceId(), r.preparationId(), r.action().name(), r.vehicleId(),
                r.originStationId(), r.destinationStationId(), r.stationId(), r.stationVersion(), r.destinationVersion(),
                r.destinationHeld(), r.observedAt().toString(), r.issuedAt().toString());
    }

    @Override
    public Observation latest(UUID vehicleId) {
        return one("SELECT * FROM station_observations WHERE vehicle_id = ? ORDER BY version DESC LIMIT 1",
                this::observation, vehicleId);
    }

    @Override
    public Observation observation(UUID movementId) {
        return one("SELECT * FROM station_observations WHERE movement_id = ?", this::observation, movementId);
    }

    @Override
    public void insert(Observation o) {
        db.update("""
                INSERT INTO station_observations (movement_id, vehicle_id, station_id, preparation_id,
                    kind, version, observed_at) VALUES (?, ?, ?, ?, ?, ?, ?)
                """, o.movementId(), o.vehicleId(), o.stationId(), o.preparationId(), o.kind().name(),
                o.version(), o.observedAt().toString());
    }

    private <T> T one(String sql, RowMapper<T> mapper, Object... args) {
        return db.query(sql, mapper, args).stream().findFirst().orElse(null);
    }

    private Transfer transfer(ResultSet rs, int row) throws SQLException {
        return new Transfer(rs.getObject("order_id", UUID.class), rs.getObject("preparation_id", UUID.class),
                rs.getObject("vehicle_id", UUID.class), rs.getObject("origin_station_id", UUID.class),
                rs.getObject("destination_station_id", UUID.class), Phase.valueOf(rs.getString("phase")),
                rs.getObject("latest_evidence_id", UUID.class));
    }

    private Receipt receipt(ResultSet rs) throws SQLException {
        return new Receipt(rs.getObject("order_id", UUID.class), rs.getObject("evidence_id", UUID.class),
                rs.getObject("preparation_id", UUID.class), Action.valueOf(rs.getString("action")),
                rs.getObject("vehicle_id", UUID.class), rs.getObject("origin_station_id", UUID.class),
                rs.getObject("destination_station_id", UUID.class), rs.getObject("station_id", UUID.class),
                rs.getLong("station_version"), rs.getLong("destination_version"), rs.getBoolean("destination_held"),
                Instant.parse(rs.getString("observed_at")), Instant.parse(rs.getString("issued_at")));
    }

    private Observation observation(ResultSet rs, int row) throws SQLException {
        return new Observation(rs.getObject("movement_id", UUID.class), rs.getObject("vehicle_id", UUID.class),
                rs.getObject("station_id", UUID.class), rs.getObject("preparation_id", UUID.class),
                Kind.valueOf(rs.getString("kind")), rs.getLong("version"), Instant.parse(rs.getString("observed_at")));
    }
}
