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
