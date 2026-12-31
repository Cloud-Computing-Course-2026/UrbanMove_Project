package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import java.util.Optional;
import java.util.UUID;

public interface ReservationRepository {
    /** @throws ReservationConflictException si choca con otra reserva. La transacción en curso ya no se puede usar */
    void add(Reservation reservation);

    /** Solo si es de ese usuario: una reserva ajena se trata igual que una inexistente. */
    Optional<Reservation> findOwned(UUID id, UUID userId);

    Optional<Reservation> findByIdempotencyKey(UUID userId, UUID idempotencyKey);

    /** Guarda el cambio si nadie ha modificado antes la reserva. Con false hay que volver a leerla y decidir. */
    boolean update(Reservation changed);
}
