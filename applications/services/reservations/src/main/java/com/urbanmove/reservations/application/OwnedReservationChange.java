package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.TransitionRejectedException;
import com.urbanmove.reservations.domain.TransitionRejectedException.Reason;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BiFunction;

/** Lo común a confirmar y cancelar: leer la reserva propia, cambiarla y, si ha vencido, dejarla caducada. */
final class OwnedReservationChange {
    /** @param changed false si la petición estaba repetida y no había nada que cambiar */
    record Result(Reservation reservation, boolean changed) {
    }

    private record Attempt(Result result, TransitionRejectedException rejection) {
    }

    private final ReservationRepository reservations;
    private final ReservationChanges changes;
    private final Clock clock;

    OwnedReservationChange(ReservationRepository reservations, ReservationChanges changes, Clock clock) {
        this.reservations = reservations;
        this.changes = changes;
        this.clock = clock;
    }

    /** @param save guarda el paso de la primera reserva a la segunda en ese instante, dentro de la transacción */
    Result apply(UUID id, UUID userId, BiFunction<Reservation, Instant, Reservation> change, Saver save) {
        Attempt attempt = changes.atomically(() -> {
            Reservation current = reservations.findOwned(id, userId).orElseThrow(ReservationNotFoundException::new);
            Instant now = clock.instant();
            try {
                Reservation changed = change.apply(current, now);
                save.save(current, changed, now);
                return new Attempt(new Result(changed, changed != current), null);
            } catch (TransitionRejectedException rejection) {
                if (rejection.reason() == Reason.RESERVATION_EXPIRED) {
                    changes.expire(current, now);
                }
                // Se devuelve en lugar de lanzarse para que la caducidad quede guardada.
                return new Attempt(null, rejection);
            }
        });
        if (attempt.rejection() != null) {
            throw attempt.rejection();
        }
        return attempt.result();
    }

    interface Saver {
        void save(Reservation before, Reservation after, Instant now);
    }
}
