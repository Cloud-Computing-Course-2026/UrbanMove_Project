package com.urbanmove.reservations.application;

/**
 * Lo que Reservas necesita saber de una respuesta de Flota.
 *
 * @param controlTag etiqueta para liberar después; solo en ASSIGNED
 */
public record FleetAnswer(Kind kind, String controlTag) {
    public enum Kind {
        /** El vehículo está asignado a esta operación. */
        ASSIGNED,
        /** La asignación de esta operación ya está liberada. */
        RELEASED,
        VEHICLE_UNAVAILABLE,
        /** No existe el vehículo, al asignar, o la asignación, al consultar o liberar. */
        NOT_FOUND,
        /** No se sabe si Flota ha llegado a hacer la operación: se puede repetir igual. */
        NO_ANSWER,
        /** Flota no debería contestar esto. Repetirlo no lo arregla: lo revisa una persona. */
        UNEXPECTED
    }

    public static FleetAnswer assigned(String controlTag) {
        return new FleetAnswer(Kind.ASSIGNED, controlTag);
    }

    public static FleetAnswer of(Kind kind) {
        return new FleetAnswer(kind, null);
    }
}
