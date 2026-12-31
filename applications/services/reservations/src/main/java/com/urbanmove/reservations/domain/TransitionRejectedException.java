package com.urbanmove.reservations.domain;

/** La reserva no admite el cambio pedido. La reserva original no se modifica. */
public class TransitionRejectedException extends RuntimeException {
    public enum Reason {
        /** Ha vencido, aunque todavía no conste como EXPIRED. */
        RESERVATION_EXPIRED,
        /** Flota aún no ha asignado el vehículo. */
        ASSIGNMENT_PENDING,
        /** Se intenta caducar antes del vencimiento. */
        NOT_DUE,
        /** El estado actual no permite el cambio. */
        INVALID_TRANSITION
    }

    private final Reason reason;

    public TransitionRejectedException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
