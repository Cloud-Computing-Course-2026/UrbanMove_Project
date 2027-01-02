package com.urbanmove.geolocation.application;

import static com.urbanmove.geolocation.domain.ParkingDecision.Refusal.OUTSIDE_ZONES;
import static com.urbanmove.geolocation.domain.ParkingDecision.Refusal.PARKING_NOT_ALLOWED;
import static com.urbanmove.geolocation.domain.ParkingDecision.Refusal.ZONE_INACTIVE;
import static com.urbanmove.geolocation.domain.ParkingDecision.Refusal.ZONE_NOT_FOUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.geolocation.domain.ParkingDecision;
import com.urbanmove.geolocation.domain.Zone;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Reglas del aparcamiento sin Spring ni base de datos. Todas las zonas contienen el punto, salvo las FAR. */
class ParkingCheckTest {
    private static final UUID LOW = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID MIDDLE = UUID.fromString("00000000-0000-0000-0000-000000000002");
    /** Java compara los UUID con signo y este le parecería el menor. */
    private static final UUID HIGH = UUID.fromString("80000000-0000-0000-0000-000000000000");
    private static final String HERE = "aquí";
    private static final String FAR = "lejos";
    private static final String UNREADABLE = "ilegible";

    private final List<Zone> zones = new ArrayList<>();
    private final ParkingCheck parking = new ParkingCheck(new StoredZones(), new NamedGeofences());

    @Test
    void aPointInAZoneThatAllowsParkingIsAllowed() {
        zone(LOW, true, true, HERE);
        zone(MIDDLE, true, false, FAR);

        assertThat(atPoint()).isEqualTo(new ParkingDecision(LOW, null));
        assertThat(atPoint().allowed()).isTrue();
    }

    @Test
    void whenZonesOverlapTheOneThatForbidsWins() {
        zone(LOW, true, true, HERE);
        zone(HIGH, true, false, HERE);
        zone(MIDDLE, true, true, HERE);

        assertThat(atPoint()).isEqualTo(new ParkingDecision(HIGH, PARKING_NOT_ALLOWED));
        assertThat(atPoint().allowed()).isFalse();
    }

    @Test
    void amongEqualsTheLowestIdentifierDecides() {
        zone(HIGH, true, true, HERE);
        zone(MIDDLE, true, true, HERE);
        assertThat(atPoint()).isEqualTo(new ParkingDecision(MIDDLE, null));

        zones.clear();
        zone(HIGH, true, false, HERE);
        zone(MIDDLE, true, false, HERE);
        assertThat(atPoint()).isEqualTo(new ParkingDecision(MIDDLE, PARKING_NOT_ALLOWED));
    }

    @Test
    void inactiveZonesDoNotCount() {
        zone(LOW, true, true, HERE);
        zone(MIDDLE, false, false, HERE);
        assertThat(atPoint()).as("una inactiva no prohíbe").isEqualTo(new ParkingDecision(LOW, null));

        zones.clear();
        zone(LOW, false, true, HERE);
        assertThat(atPoint()).as("una inactiva no permite").isEqualTo(new ParkingDecision(null, OUTSIDE_ZONES));
    }

    @Test
    void aPointOutsideEveryZoneIsRefused() {
        assertThat(atPoint()).isEqualTo(new ParkingDecision(null, OUTSIDE_ZONES));
        zone(LOW, true, true, FAR);
        assertThat(atPoint()).isEqualTo(new ParkingDecision(null, OUTSIDE_ZONES));
    }

    @Test
    void anUnreadableActiveZoneIsAFailureAndNotAnAnswer() {
        zone(LOW, true, true, HERE);
        zone(MIDDLE, true, false, UNREADABLE);
        assertThatThrownBy(this::atPoint).isInstanceOf(ParkingCheckUnavailableException.class)
                .hasMessageContaining(MIDDLE.toString());

        zones.remove(1);
        zone(MIDDLE, false, false, UNREADABLE);
        assertThat(atPoint().allowed()).as("si está inactiva no importa").isTrue();
    }

    @Test
    void aZoneIsCheckedByItself() {
        zone(LOW, true, true, HERE);
        zone(MIDDLE, true, false, HERE);
        zone(HIGH, false, true, HERE);
        UUID unknown = UUID.randomUUID();

        assertThat(parking.inZone(LOW)).isEqualTo(new ParkingDecision(LOW, null));
        assertThat(parking.inZone(MIDDLE)).isEqualTo(new ParkingDecision(MIDDLE, PARKING_NOT_ALLOWED));
        assertThat(parking.inZone(HIGH)).isEqualTo(new ParkingDecision(HIGH, ZONE_INACTIVE));
        assertThat(parking.inZone(unknown)).isEqualTo(new ParkingDecision(unknown, ZONE_NOT_FOUND));
    }

    private ParkingDecision atPoint() {
        return parking.atPoint(-15.43, 28.14);
    }

    private void zone(UUID id, boolean active, boolean parkingAllowed, String geofence) {
        zones.add(new Zone(id, "Zona " + id, active, parkingAllowed, geofence));
    }

    private static final class NamedGeofences implements GeofenceRules {
        @Override
        public boolean isUsable(String geofence) {
            return !UNREADABLE.equals(geofence);
        }

        @Override
        public boolean covers(String geofence, double longitude, double latitude) {
            if (!isUsable(geofence)) {
                throw new UnusableGeofenceException();
            }
            return HERE.equals(geofence);
        }
    }

    private final class StoredZones implements ZoneRepository {
        @Override
        public List<Zone> findAll(boolean includeInactive) {
            return zones.stream().filter(zone -> zone.active() || includeInactive).toList();
        }

        @Override
        public Optional<Zone> find(UUID id) {
            return zones.stream().filter(zone -> zone.id().equals(id)).findFirst();
        }

        @Override
        public Zone insert(Zone zone) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Zone> updateDetails(Zone zone) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Zone> updateStatus(UUID id, boolean active) {
            throw new UnsupportedOperationException();
        }
    }
}
