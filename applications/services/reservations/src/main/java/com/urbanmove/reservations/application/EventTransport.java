package com.urbanmove.reservations.application;

/** Puerto del bus de eventos. */
public interface EventTransport {
    /**
     * Vuelve solo cuando el bus ha confirmado el evento y lo ha entregado al menos a una cola.
     *
     * @throws EventNotPublishedException en cualquier otro caso, también si no se sabe qué ha pasado
     */
    void publish(PendingEvent event);
}
