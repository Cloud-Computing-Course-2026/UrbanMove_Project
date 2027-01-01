package com.urbanmove.reservations.application;

import java.time.Duration;
import java.util.Optional;

/** Puerto de lectura de la outbox. Cada operación es una transacción corta, que termina antes de volver. */
public interface PendingEvents {
    /** Reclama un evento. Si en ese tiempo no se marca ni se aplaza, otra réplica podrá retomarlo. */
    Optional<PendingEvent> claimNext(Duration claimTime);

    /** @return false si la reclamación ya no es la vigente, y entonces no cambia nada */
    boolean markSent(PendingEvent event);

    /** @return false si la reclamación ya no es la vigente, y entonces no cambia nada */
    boolean retryAfter(PendingEvent event, Duration delay);
}
