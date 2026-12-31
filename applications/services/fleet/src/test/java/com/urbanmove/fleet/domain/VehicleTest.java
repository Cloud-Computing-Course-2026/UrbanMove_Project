package com.urbanmove.fleet.domain;

import com.urbanmove.fleet.domain.Fleet.*;
import java.time.LocalDate;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VehicleTest {
    private final UUID id = UUID.randomUUID();

    private static void rejects(String code, ThrowingCallable operation) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(Failure.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }

    @Test
    void partialEditsPreserveWithdrawnStatusAndOnlyChangesIncrementVersion() {
        var date = LocalDate.of(2024, 1, 1);
        var vehicle = new Vehicle(id, VehicleType.BICYCLE, "WITHDRAWN", 3, "City", "A", date);
        var updated = vehicle.edit(new Edit(null, " B ", null));
        assertThat(updated).isEqualTo(new Vehicle(id, VehicleType.BICYCLE, "WITHDRAWN", 4, "City", "B", date));
        assertThat(updated.edit(new Edit(null, "B", null))).isSameAs(updated);
        assertThat(updated.edit(new Edit(null, null, date.plusDays(1))))
                .isEqualTo(new Vehicle(id, VehicleType.BICYCLE, "WITHDRAWN", 5, "City", "B", date.plusDays(1)));
    }

    @Test
    void withdrawalRejectsConflictingActivityAndRepeatedPendingRequests() {
        var vehicle = Vehicle.register(id, VehicleType.SCOOTER);
        var assigned = new Activity(true, false, null, null);
        rejects("CONFLICT", () -> vehicle.withdraw(assigned));
        rejects("CONFLICT", () -> vehicle.withdraw(new Activity(false, false, UUID.randomUUID(), null)));
        var pending = vehicle.assign().withdraw(assigned);
        rejects("CONFLICT", () -> pending.withdraw(assigned));
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,true"})
    void assignmentOrTransferBlocksReturnAndRetirement(boolean assigned, boolean inTransfer) {
        var order = UUID.randomUUID();
        var available = Vehicle.register(id, VehicleType.BICYCLE);
        var withdrawn = available.withdraw(new Activity(false, false, null, null));
        rejects("CONFLICT", () -> withdrawn.returnToService(new ReturnToService(order),
                new Activity(assigned, inTransfer, order, null)));
        rejects("CONFLICT", () -> available.retire(new Retirement("Damage", null),
                new Activity(assigned, inTransfer, null, null)));
    }

    @Test
    void retirementRejectsUnrelatedWorkOrders() {
        var order = UUID.randomUUID();
        var available = Vehicle.register(id, VehicleType.BICYCLE);
        var idle = new Activity(false, false, null, null);
        rejects("CONFLICT", () -> available.retire(new Retirement("Damage", order), idle));
        rejects("CONFLICT", () -> available.retire(new Retirement("Damage", null),
                new Activity(false, false, order, null)));
        var withdrawn = available.withdraw(idle);
        rejects("CONFLICT", () -> withdrawn.retire(new Retirement("Damage", UUID.randomUUID()),
                new Activity(false, false, order, order)));
    }

    @Test
    void missingRequiredChangeFieldsAreBadRequests() {
        rejects("BAD_REQUEST", () -> new Withdrawal(null, "Damage"));
        rejects("BAD_REQUEST", () -> new Withdrawal(UUID.randomUUID(), null));
        rejects("BAD_REQUEST", () -> new ReturnToService(null));
        rejects("BAD_REQUEST", () -> new Retirement(null, null));
        rejects("BAD_REQUEST", () -> new Edit(null, null, null));
    }

    @Test
    void editRejectsBlankOversizedOrNullCharacterText() {
        rejects("INVALID_CONTENT", () -> new Edit("  ", null, null));
        rejects("INVALID_CONTENT", () -> new Edit("X".repeat(121), null, null));
        rejects("INVALID_CONTENT", () -> new Edit("A\0B", null, null));
    }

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
    void pendingWithdrawalGoesStraightToWorkshopOnRelease() {
        var assigned = Vehicle.register(id, VehicleType.SCOOTER).assign();
        var pending = assigned.withdraw(new Activity(true, false, null, null));
        assertThat(pending.pendingWithdrawal()).isTrue();
        assertThat(pending.status()).isEqualTo("ASSIGNED");
        assertThat(pending.version()).isEqualTo(2);
        assertThat(pending.release()).isEqualTo(new Vehicle(id, VehicleType.SCOOTER, "WITHDRAWN", 3));
        assertThatThrownBy(() -> assigned.withdraw(new Activity(false, false, null, null)))
                .isInstanceOf(Failure.class);
    }

    @Test
    void withdrawalRequiresConsistentActivityAndReturnRequiresClearanceForService() {
        var available = Vehicle.register(id, VehicleType.BICYCLE);
        var order = UUID.randomUUID();
        var confirmation = new ReturnToService(order);
        assertThatThrownBy(() -> available.withdraw(new Activity(false, true, null, null)))
                .isInstanceOf(Failure.class);
        var withdrawn = available.withdraw(new Activity(false, false, null, null));
        assertThatThrownBy(() -> withdrawn.returnToService(confirmation, new Activity(false, false, order, order)))
                .isInstanceOf(Failure.class);
        var returned = withdrawn.returnToService(confirmation, new Activity(false, false, order, null));
        assertThat(returned).isEqualTo(new Vehicle(id, VehicleType.BICYCLE, "AVAILABLE", 2));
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
