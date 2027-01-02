package com.urbanmove.reservations.application;

import java.time.Duration;
import java.util.Optional;

/**
 * Publica los eventos guardados en la outbox. Puede ejecutarse en varias réplicas a la vez.
 * Entrega al menos una vez: si el proceso cae después de enviar y antes de marcarlo, el mismo evento se reenvía con
 * el mismo identificador y el consumidor lo descarta.
 */
public final class PublishReservationEvents {
    private final PendingEvents pending;
    private final EventTransport transport;

    public PublishReservationEvents(PendingEvents pending, EventTransport transport) {
        this.pending = pending;
        this.transport = transport;
    }

    /**
     * @return false si no había ningún evento que enviar
     * @throws EventNotPublishedException si no se ha podido publicar; el evento queda aplazado, nunca se descarta
     */
    public boolean publishNext() {
        Optional<PendingEvent> claimed = pending.claimNext(RetryPolicy.ATTEMPT);
        claimed.ifPresent(this::publish);
        return claimed.isPresent();
    }

    private void publish(PendingEvent event) {
        try {
            transport.publish(event);
        } catch (EventNotPublishedException failure) {
            pending.retryAfter(event, RetryPolicy.delayAfter(event.attempts() - 1));
            throw failure;
        }
        pending.markSent(event);
    }
}
