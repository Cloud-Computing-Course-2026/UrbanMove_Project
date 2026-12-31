package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.*;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FleetServiceTest {
    private final FleetStore store = mock(FleetStore.class);
    private final FleetOperations fleet = new FleetService(store);
    private final UUID id = UUID.randomUUID();
    private final UUID operation = UUID.randomUUID();
    private final Vehicle available = Vehicle.register(id, VehicleType.BICYCLE);

    @BeforeEach
    void executeUnitOfWork() {
        when(store.atomic(any())).thenAnswer(call -> call.getArgument(0, Supplier.class).get());
    }

    @Test
    void invalidHistoryRangesAreRejectedBeforeAccessingStorage() {
        assertFailure("BAD_REQUEST", () -> fleet.history(id, -1, 0));
        assertFailure("BAD_REQUEST", () -> fleet.history(id, -1, 101));
        assertFailure("BAD_REQUEST", () -> fleet.history(id, -2, 10));
        verifyNoInteractions(store);
    }

    @Test
    void registrationReturnsTheStoredSnapshotAndRejectsChangedType() {
        when(store.insertIfAbsent(available)).thenReturn(true, false);
        when(store.findVehicle(id)).thenReturn(Optional.of(available), Optional.of(available.assign()));
        assertThat(fleet.register(id, VehicleType.BICYCLE)).isEqualTo(new Result<>(available, true));
        assertThat(fleet.register(id, VehicleType.BICYCLE)).isEqualTo(new Result<>(available.assign(), false));
        assertFailure("CONFLICT", () -> fleet.register(id, VehicleType.SCOOTER));
        verify(store, never()).updateVehicle(any());
    }

    @Test
    void claimSerializesOperationBeforeVehicleAndWritesBothChanges() {
        when(store.lockVehicle(id)).thenReturn(Optional.of(available));
        Assignment active = new Assignment(operation, id, null);
        assertThat(fleet.claim(operation, id)).isEqualTo(new Result<>(active, true));
        var order = inOrder(store);
        order.verify(store).atomic(any());
        order.verify(store).lockOperation(operation);
        order.verify(store).findAssignment(operation);
        order.verify(store).lockVehicle(id);
        order.verify(store).insertAssignment(active);
        order.verify(store).updateVehicle(available.assign());
    }

    @Test
    void existingOperationCannotBeRedirected() {
        Assignment active = new Assignment(operation, id, null);
        when(store.findAssignment(operation)).thenReturn(Optional.of(active));
        assertThat(fleet.claim(operation, id)).isEqualTo(new Result<>(active, false));
        assertFailure("CONFLICT", () -> fleet.claim(operation, UUID.randomUUID()));
        verify(store, never()).lockVehicle(any());
        verify(store, never()).insertAssignment(any());
    }

    @Test
    void busyVehicleDoesNotConsumeAnOperation() {
        when(store.lockVehicle(id)).thenReturn(Optional.of(available.assign()));
        assertFailure("CONFLICT", () -> fleet.claim(operation, id));
        verify(store, never()).insertAssignment(any());
        verify(store, never()).updateVehicle(any());
    }

    @Test
    void releaseReturnsPersistedTimeAndRetriesNeverTouchANewerClaim() {
        Assignment active = new Assignment(operation, id, null);
        Assignment released = new Assignment(operation, id, Instant.parse("2026-12-16T12:00:00Z"));
        when(store.findAssignment(operation)).thenReturn(Optional.of(active), Optional.of(released));
        when(store.lockVehicle(id)).thenReturn(Optional.of(available.assign()));
        when(store.markReleased(operation)).thenReturn(released);

        assertThat(fleet.release(operation)).isEqualTo(released);
        assertThat(fleet.release(operation)).isEqualTo(released);
        assertThat(fleet.claim(operation, id)).isEqualTo(new Result<>(released, false));
        verify(store, times(3)).lockOperation(operation);
        verify(store).lockVehicle(id);
        verify(store).markReleased(operation);
        verify(store).updateVehicle(available.assign().release());
        verify(store, never()).insertAssignment(any());
    }

    @Test
    void missingRecordsNeverCauseWrites() {
        assertFailure("NOT_FOUND", () -> fleet.vehicle(id));
        assertFailure("NOT_FOUND", () -> fleet.assignment(operation));
        assertFailure("NOT_FOUND", () -> fleet.claim(operation, id));
        assertFailure("NOT_FOUND", () -> fleet.release(operation));
        verify(store, never()).insertAssignment(any());
        verify(store, never()).markReleased(any());
        verify(store, never()).updateVehicle(any());
    }

    private static void assertFailure(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(Failure.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }
}
