package com.urbanmove.geolocation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.geolocation.domain.InvalidZoneException;
import com.urbanmove.geolocation.domain.Zone;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Reglas del catálogo sin Spring ni base de datos. */
class ZoneCatalogTest {
    private static final UUID ID = UUID.fromString("5d0c7c0e-6f0b-4a53-9c1e-3b1f0a7f2d11");
    private static final String VALID = "válida";
    private static final String INVALID = "inválida";

    private final InMemoryZones zones = new InMemoryZones();
    private final ZoneCatalog catalog = new ZoneCatalog(zones, new FakeGeofences(), () -> ID);

    @Test
    void aNewZoneStartsInactiveWithACleanName() {
        assertThat(catalog.create("  Triana ", true, VALID)).isEqualTo(new Zone(ID, "Triana", false, true, VALID));
    }

    @Test
    void anInactiveZoneOnlyExistsForWhoManagesZones() {
        catalog.create("Triana", true, VALID);

        assertThatThrownBy(() -> catalog.get(ID, false)).isInstanceOf(ZoneNotFoundException.class);
        assertThat(catalog.get(ID, true).name()).isEqualTo("Triana");
        assertThat(catalog.list(false)).isEmpty();
        assertThat(catalog.list(true)).hasSize(1);

        catalog.changeStatus(ID, true);

        assertThat(catalog.get(ID, false).active()).isTrue();
        assertThat(catalog.list(false)).hasSize(1);
    }

    @Test
    void editingKeepsTheStatus() {
        catalog.create("Triana", true, VALID);
        catalog.changeStatus(ID, true);

        assertThat(catalog.edit(ID, "Vegueta", false, VALID)).isEqualTo(new Zone(ID, "Vegueta", true, false, VALID));
    }

    @Test
    void anInvalidGeofenceIsNeverStored() {
        assertThatThrownBy(() -> catalog.create("Triana", true, INVALID)).isInstanceOf(InvalidZoneException.class);
        catalog.create("Triana", true, VALID);
        assertThatThrownBy(() -> catalog.edit(ID, "Triana", true, INVALID)).isInstanceOf(InvalidZoneException.class);
        assertThat(catalog.get(ID, true).geofence()).isEqualTo(VALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "con\nsalto", "con\u0000nulo"})
    void anInvalidNameIsRejected(String name) {
        assertThatThrownBy(() -> catalog.create(name, true, VALID)).isInstanceOf(InvalidZoneException.class);
    }

    @Test
    void theNameHasAMaximumLength() {
        assertThat(catalog.create("a".repeat(100), true, VALID).name()).hasSize(100);
        assertThatThrownBy(() -> catalog.edit(ID, "a".repeat(101), true, VALID)).isInstanceOf(InvalidZoneException.class);
    }

    /** Una zona insertada a mano antes de la API puede tener una geocerca inservible: se corrige antes de activarla. */
    @Test
    void anUnusableStoredGeofenceCannotBeActivatedButCanBeDeactivated() {
        zones.insert(new Zone(ID, "", true, false, INVALID));

        assertThatThrownBy(() -> catalog.changeStatus(ID, true)).isInstanceOf(UnusableGeofenceException.class);
        assertThat(catalog.changeStatus(ID, false).active()).isFalse();
    }

    @Test
    void anUnknownZoneCannotBeChanged() {
        assertThatThrownBy(() -> catalog.edit(ID, "Triana", true, VALID)).isInstanceOf(ZoneNotFoundException.class);
        assertThatThrownBy(() -> catalog.changeStatus(ID, true)).isInstanceOf(ZoneNotFoundException.class);
        assertThatThrownBy(() -> catalog.changeStatus(ID, false)).isInstanceOf(ZoneNotFoundException.class);
    }

    private static final class FakeGeofences implements GeofenceRules {
        @Override
        public boolean isUsable(String geofence) {
            return VALID.equals(geofence);
        }

        @Override
        public boolean covers(String geofence, double longitude, double latitude) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class InMemoryZones implements ZoneRepository {
        private final Map<UUID, Zone> stored = new LinkedHashMap<>();

        @Override
        public List<Zone> findAll(boolean includeInactive) {
            return stored.values().stream().filter(zone -> zone.active() || includeInactive).toList();
        }

        @Override
        public Optional<Zone> find(UUID id) {
            return Optional.ofNullable(stored.get(id));
        }

        @Override
        public Zone insert(Zone zone) {
            stored.put(zone.id(), zone);
            return zone;
        }

        @Override
        public Optional<Zone> updateDetails(Zone zone) {
            return Optional.ofNullable(stored.computeIfPresent(zone.id(), (id, old) -> zone));
        }

        @Override
        public Optional<Zone> updateStatus(UUID id, boolean active) {
            return Optional.ofNullable(stored.computeIfPresent(id, (key, old) ->
                    new Zone(id, old.name(), active, old.parkingAllowed(), old.geofence())));
        }
    }
}
