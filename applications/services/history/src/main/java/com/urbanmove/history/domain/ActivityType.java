package com.urbanmove.history.domain;

/** Tipos de actividad del historial de usuario. Faltan los de viajes, que llegarán con sus eventos. */
public enum ActivityType {
    ACCOUNT_CREATED,
    VEHICLE_RESERVED,
    RESERVATION_CANCELLED,
    RESERVATION_EXPIRED
}
