package com.urbanmove.fleet.domain;

import com.urbanmove.fleet.domain.Fleet.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VehicleTest {
    private final UUID id = UUID.randomUUID();

    @Test
    void metadataSurvivesAssignmentReleaseAndRetirement() {
        var date = java.time.LocalDate.of(2022, 1, 1);
        Vehicle edited = Vehicle.register(id, VehicleType.BICYCLE).edit(new Edit(" A ", "B", date));
        assertThat(edited.edit(new Edit("A", null, null))).isSameAs(edited);
        Vehicle retired = edited.assign().release().retire(new Retirement("Damage", null),
                new Activity(false, false, null, null));
        assertThat(retired).isEqualTo(new Vehicle(id, VehicleType.BICYCLE, "RETIRED", 4, "A", "B", date));
        assertThatThrownBy(() -> retired.edit(new Edit("C", null, null))).isInstanceOf(Failure.class);
        assertThatThrownBy(retired::assign).isInstanceOf(Failure.class);
    }

    @Test
    void withdrawalRequiresClearanceForTheCurrentOrder() {
        UUID order = UUID.randomUUID();
        var request = new Retirement("Damage", order);
        var vehicle = new Vehicle(id, VehicleType.SCOOTER, "WITHDRAWN", 3);
        assertThatThrownBy(() -> vehicle.retire(request, new Activity(false, false, order, null)))
                .isInstanceOf(Failure.class);
        assertThatThrownBy(() -> vehicle.retire(request, new Activity(false, false, order, UUID.randomUUID())))
                .isInstanceOf(Failure.class);
        assertThat(vehicle.retire(request, new Activity(false, false, order, order)).status()).isEqualTo("RETIRED");
    }

    @Test
    void changesStateAndVersionWithoutMutatingEarlierSnapshots() {
        Vehicle original = Vehicle.register(id, VehicleType.SCOOTER);
        Vehicle assigned = original.assign();
        Vehicle released = assigned.release();

        assertThat(original).isEqualTo(new Vehicle(id, VehicleType.SCOOTER, "AVAILABLE", 0));
        assertThat(assigned).isEqualTo(new Vehicle(id, VehicleType.SCOOTER, "ASSIGNED", 1));
        assertThat(released).isEqualTo(new Vehicle(id, VehicleType.SCOOTER, "AVAILABLE", 2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ASSIGNED", "WITHDRAWN", "RETIRED", "UNKNOWN"})
    void onlyAvailableVehiclesCanBeAssigned(String status) {
        Vehicle vehicle = new Vehicle(id, VehicleType.BICYCLE, status, 5);
        assertThatThrownBy(vehicle::assign).isInstanceOfSatisfying(Failure.class,
                failure -> assertThat(failure.code()).isEqualTo("CONFLICT"));
    }

    @Test
    void releasingAnUnassignedVehicleIsNotAValidTransition() {
        Vehicle vehicle = Vehicle.register(id, VehicleType.BICYCLE);
        assertThatThrownBy(vehicle::release).isInstanceOf(Failure.class);
    }
}
