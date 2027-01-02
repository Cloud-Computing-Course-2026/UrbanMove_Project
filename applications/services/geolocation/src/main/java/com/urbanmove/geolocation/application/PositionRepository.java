package com.urbanmove.geolocation.application;

import com.urbanmove.geolocation.domain.VehiclePosition;

/** Puerto que guarda solo la última posición de cada vehículo. */
public interface PositionRepository {
    /**
     * Comparar y guardar es una sola operación atómica.
     *
     * @return false si ya había una posición igual de reciente o más; en ese caso no cambia nada
     */
    boolean saveIfNewer(VehiclePosition position);
}
