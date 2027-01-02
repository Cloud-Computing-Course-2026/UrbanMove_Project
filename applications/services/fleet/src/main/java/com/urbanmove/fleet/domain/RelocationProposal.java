package com.urbanmove.fleet.domain;

import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import java.util.UUID;

/** Submission is immutable. No assignment or station hold exists at this point. */
public record RelocationProposal(UUID proposalId, Demand request) {
    public record Demand(UUID demandWindowId, UUID originStationId, UUID destinationStationId,
                         VehicleType vehicleType) {
        public Demand {
            if (demandWindowId == null || originStationId == null || destinationStationId == null || vehicleType == null) {
                throw new Failure("BAD_REQUEST", "Incomplete relocation demand");
            }
            if (originStationId.equals(destinationStationId)) {
                throw new Failure("INVALID_CONTENT", "Origin and destination must differ");
            }
        }
    }
}
