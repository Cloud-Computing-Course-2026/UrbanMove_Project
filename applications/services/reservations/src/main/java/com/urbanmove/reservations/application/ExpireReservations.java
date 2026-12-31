package com.urbanmove.reservations.application;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Caduca un lote de reservas vencidas, empezando por las más antiguas. Puede ejecutarse varias veces a la vez.
 * No llama a Flota: deja anotada la liberación y la hace el reconciliador.
 */
public final class ExpireReservations {
    static final int MAX_PER_CALL = 100;
    /** Pasado este tiempo no empieza otra. La función espera 10 s y la última puede tardar 3 s en obtener conexión. */
    static final Duration TIME_BUDGET = Duration.ofSeconds(3);
    private static final Logger LOG = System.getLogger(ExpireReservations.class.getName());

    /** @param hasMore quedan vencidas: no han cabido, han fallado o las tiene bloqueadas otro proceso */
    public record Result(int expired, boolean hasMore) {
    }

    private final ReservationRepository reservations;
    private final ReservationChanges changes;
    private final Clock clock;

    ExpireReservations(ReservationRepository reservations, ReservationChanges changes, Clock clock) {
        this.reservations = reservations;
        this.changes = changes;
        this.clock = clock;
    }

    public Result expireDue() {
        Instant start = clock.instant();
        Instant stopAt = start.plus(TIME_BUDGET);
        int expired = 0;
        for (UUID id : reservations.findDueIds(start, MAX_PER_CALL)) {
            if (!clock.instant().isBefore(stopAt)) {
                break;
            }
            if (expire(id)) {
                expired++;
            }
        }
        return new Result(expired, !reservations.findDueIds(clock.instant(), 1).isEmpty());
    }

    /** Cada una en su transacción: si falla, se deshace solo ella y se sigue con la siguiente. */
    private boolean expire(UUID id) {
        try {
            return changes.atomically(() -> {
                Instant now = clock.instant();
                return reservations.lockDue(id, now).map(due -> {
                    changes.expire(due, now);
                    return true;
                }).orElse(false);
            });
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "No se ha podido caducar la reserva {0} ({1})", id,
                    failure.getClass().getSimpleName());
            return false;
        }
    }
}
