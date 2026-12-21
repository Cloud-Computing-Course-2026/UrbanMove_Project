package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface VehicleHistory {
    record Entry(Instant time, String operation, long version, String previousStatus,
                 String status, boolean pendingWithdrawal) { }

    record ChangeRecord(String operation, Vehicle before, Vehicle after, UUID operationId,
                        UUID workOrderId, String actor, String reason) {
        static ChangeRecord inventory(InventoryCommand command, Vehicle before, Vehicle after) {
            String name;
            UUID order = null;
            String reason = null;
            if (command.change() instanceof Withdrawal withdrawal) {
                name = after.pendingWithdrawal() ? "VehicleWithdrawalRequested" : "VehicleWithdrawnForMaintenance";
                order = withdrawal.workOrderId();
                reason = withdrawal.reason();
            } else if (command.change() instanceof ReturnToService confirmation) {
                name = "VehicleReturnedToService";
                order = confirmation.workOrderId();
            } else if (command.change() instanceof Retirement retirement) {
                name = "VehicleRetired";
                order = retirement.workOrderId();
                reason = retirement.reason();
            } else {
                name = "VehicleUpdated";
            }
            return new ChangeRecord(name, before, after, command.key(), order, command.actor(), reason);
        }
    }

    /** Both inserts participate in the owner's transaction. */
    void append(ChangeRecord change);
    List<Entry> history(UUID id, long after, int fetchSize);
}
