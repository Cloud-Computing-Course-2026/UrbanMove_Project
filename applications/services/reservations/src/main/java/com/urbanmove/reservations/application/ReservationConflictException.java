package com.urbanmove.reservations.application;

/** La reserva nueva choca con otra ya guardada. */
public class ReservationConflictException extends RuntimeException {
    public enum Conflict { USER_HAS_ACTIVE_RESERVATION, VEHICLE_HAS_ACTIVE_RESERVATION, IDEMPOTENCY_KEY_USED }

    private final Conflict conflict;

    public ReservationConflictException(Conflict conflict, Throwable cause) {
        super(conflict.name(), cause);
        this.conflict = conflict;
    }

    public Conflict conflict() {
        return conflict;
    }
}
