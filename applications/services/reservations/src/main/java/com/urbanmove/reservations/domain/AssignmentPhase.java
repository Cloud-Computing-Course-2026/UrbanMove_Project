package com.urbanmove.reservations.domain;

/** Situación, vista desde Reservas, de la asignación que se pide a Flota. */
public enum AssignmentPhase {
    /** Pedida, sin respuesta concluyente. */
    REQUESTED,
    /** Flota ha asignado el vehículo. */
    ASSIGNED,
    /** Hay que liberarla en Flota. */
    RELEASE_PENDING,
    /** Rechazada o liberada: no queda nada por hacer. */
    CLOSED,
    /** Respuesta inesperada de Flota: la revisa una persona. */
    NEEDS_REVIEW
}
