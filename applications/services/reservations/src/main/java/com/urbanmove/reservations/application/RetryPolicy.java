package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import java.time.Duration;
import java.time.Instant;

/** Plazos de los reintentos con Flota y con el bus de eventos. */
final class RetryPolicy {
    /** Tiempo durante el que se intenta asignar el vehículo de una reserva. */
    private static final Duration CLAIM_WINDOW = Duration.ofSeconds(60);
    /** Margen para que llegue a Flota una petición de asignar que siguiera en camino. */
    private static final Duration LATE_CLAIM_MARGIN = Duration.ofSeconds(60);
    /** Más que lo que tarda un intento completo, incluidos la renovación del token o la confirmación del bus. */
    static final Duration ATTEMPT = Duration.ofSeconds(30);
    private static final int MAX_DELAY_SECONDS = 60;

    private RetryPolicy() {
    }

    /** Hasta entonces nadie más la retoma. Si este proceso cae, el reconciliador sigue desde ahí. */
    static Instant endOfAttempt(Instant now) {
        return now.plus(ATTEMPT);
    }

    /** 1, 2, 4... segundos, con un máximo de 60. */
    static Instant next(Instant now, int attempts) {
        return now.plus(delayAfter(attempts));
    }

    /** 1, 2, 4... segundos, con un máximo de 60. */
    static Duration delayAfter(int attempts) {
        return Duration.ofSeconds(Math.min(MAX_DELAY_SECONDS, 1L << Math.min(attempts, 6)));
    }

    static Instant claimDeadline(Reservation reservation) {
        return reservation.createdAt().plus(CLAIM_WINDOW);
    }

    /**
     * Desde cuándo es definitivo que Flota no conozca la operación. El último intento de asignar empieza antes de
     * claimDeadline y dura como mucho ATTEMPT: han pasado al menos 60 s desde que terminó.
     */
    static Instant notFoundIsFinalAt(Reservation reservation) {
        return claimDeadline(reservation).plus(ATTEMPT).plus(LATE_CLAIM_MARGIN);
    }
}
