package com.urbanmove.reservations.domain;

/** Estados del ADR-14. Ninguna operación produce todavía STARTING ni CONSUMED: llegarán con la integración de Viajes. */
public enum ReservationStatus {
    PENDING, CONFIRMED, STARTING, CONSUMED, CANCELLED, EXPIRED
}
