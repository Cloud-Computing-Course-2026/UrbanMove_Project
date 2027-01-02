package com.urbanmove.fleet.domain;

import com.urbanmove.fleet.domain.Fleet.*;
import java.util.UUID;

public record RelocationDecision(UUID proposalId, UUID actor, UUID vehicleId, Long vehicleVersion,
                                 UUID evidenceId, String reason) {
    public RelocationDecision {
        boolean valid = reason == null
                ? vehicleId != null && vehicleVersion != null && vehicleVersion >= 0 && evidenceId != null
                : vehicleId == null && vehicleVersion == null && evidenceId == null
                    && !reason.isBlank() && reason.codePointCount(0, reason.length()) <= 240 && reason.indexOf(0) < 0;
        if (!valid) throw new Failure("BAD_REQUEST", "Invalid relocation decision");
    }

    public void requireEligible(Vehicle vehicle, Activity activity, VehicleType type) {
        if (vehicle.version() != vehicleVersion) throw new Failure("STALE_VERSION", "Vehicle version changed");
        vehicle.requireType(type);
        if (activity.assigned() || activity.inTransfer() || activity.workOrderId() != null || vehicle.pendingWithdrawal()) {
            throw new Failure("CONFLICT", "Vehicle already engaged");
        }
        if (!"AVAILABLE".equals(vehicle.status())) throw new Failure("CONFLICT", "Vehicle is not available");
    }

    public enum Phase { PREPARING, ABORTING, FAILED, ACCEPTED, REJECTED }

    public record Attempt(RelocationDecision decision, UUID operationId, UUID abortId, Phase phase, String error) {
        public boolean committed() { return phase == Phase.ACCEPTED || phase == Phase.REJECTED; }
    }

    public record Order(UUID orderId, UUID vehicleId, UUID originStationId, UUID destinationStationId,
                        UUID responsibleId, String state, long version, long vehicleVersion) {}
}
