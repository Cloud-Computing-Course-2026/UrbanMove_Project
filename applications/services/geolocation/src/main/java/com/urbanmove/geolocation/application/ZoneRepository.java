package com.urbanmove.geolocation.application;

import com.urbanmove.geolocation.domain.Zone;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Puerto de persistencia del catálogo. Las escrituras devuelven la zona tal como ha quedado guardada. */
public interface ZoneRepository {
    /** Ordenadas por nombre. */
    List<Zone> findAll(boolean includeInactive);

    Optional<Zone> find(UUID id);

    /** @throws ZoneNameTakenException si otra zona ya tiene ese nombre */
    Zone insert(Zone zone);

    /**
     * Cambia nombre, aparcamiento y geocerca, pero no el estado: una edición no reactiva una zona recién desactivada.
     *
     * @throws ZoneNameTakenException si otra zona ya tiene ese nombre
     */
    Optional<Zone> updateDetails(Zone zone);

    Optional<Zone> updateStatus(UUID id, boolean active);
}
