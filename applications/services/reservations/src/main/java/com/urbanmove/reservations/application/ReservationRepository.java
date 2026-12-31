package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReservationRepository {
    /** @throws ReservationConflictException si choca con otra reserva. La transacción en curso ya no se puede usar */
    void add(Reservation reservation);

    /** Solo si es de ese usuario: una reserva ajena se trata igual que una inexistente. */
    Optional<Reservation> findOwned(UUID id, UUID userId);

    /** La que ocupa el cupo del usuario, aunque ya haya vencido. */
    Optional<Reservation> findActive(UUID userId);

    /** Para los procesos internos, que no actúan en nombre de un usuario. */
    Optional<Reservation> findById(UUID id);

    /** Reservas del usuario o del vehículo que ya han vencido y siguen sin caducar, siempre en el mismo orden. */
    List<Reservation> findDue(UUID userId, UUID vehicleId, Instant now);

    /** Las vencidas que siguen sin caducar, de la más antigua a la más reciente. */
    List<UUID> findDueIds(Instant now, int limit);

    /**
     * La bloquea hasta el final de la transacción, solo si sigue vencida y sin caducar.
     * Vacío también si la está tratando otro proceso: no espera.
     */
    Optional<Reservation> lockDue(UUID id, Instant now);

    Optional<Reservation> findByIdempotencyKey(UUID userId, UUID idempotencyKey);

    /** Guarda el cambio si nadie ha modificado antes la reserva. Con false hay que volver a leerla y decidir. */
    boolean update(Reservation changed);
}
