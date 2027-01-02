package com.urbanmove.history.domain;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * Datos de un viaje en una entrada del historial. El destino, la duración y el coste solo existen al terminar.
 *
 * @param reservationId   reserva de la que viene el viaje; vacía si se inició sin reserva
 * @param preliminaryCost estimación que calcula Viajes, no un cobro; Historial no la recalcula
 */
public record RideDetails(UUID vehicleId, String vehicleType, UUID reservationId, UUID originZoneId,
                          UUID destinationZoneId, Long durationSeconds, BigDecimal preliminaryCost, String currency) {
    public RideDetails {
        Objects.requireNonNull(vehicleId, "vehicleId");
        Objects.requireNonNull(vehicleType, "vehicleType");
        Objects.requireNonNull(originZoneId, "originZoneId");
    }

    public static RideDetails started(UUID vehicleId, String vehicleType, UUID reservationId, UUID originZoneId) {
        return new RideDetails(vehicleId, vehicleType, reservationId, originZoneId, null, null, null, null);
    }

    /** El mismo viaje ya terminado. @throws IllegalArgumentException si la duración o el coste son negativos */
    public RideDetails finished(UUID destinationZoneId, long durationSeconds, BigDecimal preliminaryCost,
                                String currency) {
        Objects.requireNonNull(destinationZoneId, "destinationZoneId");
        Objects.requireNonNull(preliminaryCost, "preliminaryCost");
        Objects.requireNonNull(currency, "currency");
        if (durationSeconds < 0 || preliminaryCost.signum() < 0) {
            throw new IllegalArgumentException("La duración y el coste no pueden ser negativos");
        }
        return new RideDetails(vehicleId, vehicleType, reservationId, originZoneId, destinationZoneId, durationSeconds,
                preliminaryCost, currency);
    }
}
