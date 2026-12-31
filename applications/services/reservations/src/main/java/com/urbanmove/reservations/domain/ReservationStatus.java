package com.urbanmove.reservations.domain;

/** Estados del ADR-14. Ninguna operación produce todavía STARTING ni CONSUMED: llegarán con la integración de Viajes. */
public enum ReservationStatus {
    PENDING, CONFIRMED, STARTING, CONSUMED, CANCELLED, EXPIRED;

    /** Ocupa el cupo del usuario y del vehículo. */
    public boolean isActive() {
        return this == PENDING || this == CONFIRMED || this == STARTING;
    }
}
