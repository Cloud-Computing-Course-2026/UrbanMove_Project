package com.urbanmove.reservations.infrastructure.persistence;

import static com.urbanmove.reservations.infrastructure.persistence.Timestamps.instant;
import static com.urbanmove.reservations.infrastructure.persistence.Timestamps.utc;

import com.urbanmove.reservations.application.ReservationConflictException;
import com.urbanmove.reservations.application.ReservationConflictException.Conflict;
import com.urbanmove.reservations.application.ReservationRepository;
import com.urbanmove.reservations.domain.CancellationReason;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.ReservationStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcReservationRepository implements ReservationRepository {
    /** Índices únicos de la V2 y el conflicto que indica cada uno. */
    private static final Map<String, Conflict> CONFLICTS = Map.of(
            "uq_reservations_active_user", Conflict.USER_HAS_ACTIVE_RESERVATION,
            "uq_reservations_active_vehicle", Conflict.VEHICLE_HAS_ACTIVE_RESERVATION,
            "uq_reservations_idempotency_key", Conflict.IDEMPOTENCY_KEY_USED);

    private final JdbcClient jdbc;

    JdbcReservationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(Reservation reservation) {
        try {
            withMutableColumns(jdbc.sql("""
                    INSERT INTO reservations (public_id, user_id, vehicle_id, idempotency_key, correlation_id, status,
                        version, created_at, expires_at, vehicle_assigned_at, confirmed_at, cancelled_at,
                        cancellation_reason)
                    VALUES (:id, :userId, :vehicleId, :idempotencyKey, :correlationId, :status,
                        :version, :createdAt, :expiresAt, :assignedAt, :confirmedAt, :cancelledAt, :reason)"""), reservation)
                    .param("userId", reservation.userId())
                    .param("vehicleId", reservation.vehicleId())
                    .param("idempotencyKey", reservation.idempotencyKey())
                    .param("correlationId", reservation.correlationId())
                    .param("createdAt", utc(reservation.createdAt()))
                    .param("expiresAt", utc(reservation.expiresAt()))
                    .update();
        } catch (DuplicateKeyException duplicate) {
            throw new ReservationConflictException(conflictOf(duplicate), duplicate);
        }
    }

    @Override
    public Optional<Reservation> findOwned(UUID id, UUID userId) {
        return jdbc.sql("SELECT * FROM reservations WHERE public_id = :id AND user_id = :userId")
                .param("id", id).param("userId", userId)
                .query(JdbcReservationRepository::toReservation).optional();
    }

    @Override
    public Optional<Reservation> findActive(UUID userId) {
        return jdbc.sql("""
                SELECT * FROM reservations
                WHERE user_id = :userId AND status IN ('PENDING', 'CONFIRMED', 'STARTING')""")
                .param("userId", userId).query(JdbcReservationRepository::toReservation).optional();
    }

    @Override
    public Optional<Reservation> findById(UUID id) {
        return jdbc.sql("SELECT * FROM reservations WHERE public_id = :id").param("id", id)
                .query(JdbcReservationRepository::toReservation).optional();
    }

    @Override
    public List<Reservation> findDue(UUID userId, UUID vehicleId, Instant now) {
        return jdbc.sql("""
                SELECT * FROM reservations
                WHERE (user_id = :userId OR vehicle_id = :vehicleId)
                    AND status IN ('PENDING', 'CONFIRMED') AND expires_at <= :now
                ORDER BY id""")
                .param("userId", userId).param("vehicleId", vehicleId).param("now", utc(now))
                .query(JdbcReservationRepository::toReservation).list();
    }

    @Override
    public List<UUID> findDueIds(Instant now, int limit) {
        return jdbc.sql("""
                SELECT public_id FROM reservations
                WHERE status IN ('PENDING', 'CONFIRMED') AND expires_at <= :now
                ORDER BY expires_at, id LIMIT :limit""")
                .param("now", utc(now)).param("limit", limit)
                .query(UUID.class).list();
    }

    @Override
    public Optional<Reservation> lockDue(UUID id, Instant now) {
        return jdbc.sql("""
                SELECT * FROM reservations
                WHERE public_id = :id AND status IN ('PENDING', 'CONFIRMED') AND expires_at <= :now
                FOR UPDATE SKIP LOCKED""")
                .param("id", id).param("now", utc(now))
                .query(JdbcReservationRepository::toReservation).optional();
    }

    @Override
    public Optional<Reservation> findByIdempotencyKey(UUID userId, UUID idempotencyKey) {
        return jdbc.sql("SELECT * FROM reservations WHERE user_id = :userId AND idempotency_key = :key")
                .param("userId", userId).param("key", idempotencyKey)
                .query(JdbcReservationRepository::toReservation).optional();
    }

    @Override
    public boolean update(Reservation changed) {
        return withMutableColumns(jdbc.sql("""
                UPDATE reservations SET status = :status, version = :version, vehicle_assigned_at = :assignedAt,
                    confirmed_at = :confirmedAt, cancelled_at = :cancelledAt, cancellation_reason = :reason
                WHERE public_id = :id AND version = :version - 1"""), changed)
                .update() == 1;
    }

    private static JdbcClient.StatementSpec withMutableColumns(JdbcClient.StatementSpec sql, Reservation reservation) {
        CancellationReason reason = reservation.cancellationReason();
        return sql.param("id", reservation.id())
                .param("status", reservation.status().name())
                .param("version", reservation.version())
                .param("assignedAt", utc(reservation.assignedAt()))
                .param("confirmedAt", utc(reservation.confirmedAt()))
                .param("cancelledAt", utc(reservation.cancelledAt()))
                .param("reason", reason == null ? null : reason.name());
    }

    private static Conflict conflictOf(DuplicateKeyException duplicate) {
        String message = String.valueOf(duplicate.getMessage());
        return CONFLICTS.entrySet().stream()
                .filter(entry -> message.contains(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst().orElseThrow(() -> duplicate);
    }

    private static Reservation toReservation(ResultSet row, int rowNumber) throws SQLException {
        String reason = row.getString("cancellation_reason");
        return new Reservation(row.getObject("public_id", UUID.class), row.getObject("user_id", UUID.class),
                row.getObject("vehicle_id", UUID.class), row.getObject("idempotency_key", UUID.class),
                row.getObject("correlation_id", UUID.class), ReservationStatus.valueOf(row.getString("status")),
                row.getLong("version"), instant(row, "created_at"), instant(row, "expires_at"),
                instant(row, "vehicle_assigned_at"), instant(row, "confirmed_at"), instant(row, "cancelled_at"),
                reason == null ? null : CancellationReason.valueOf(reason));
    }
}
