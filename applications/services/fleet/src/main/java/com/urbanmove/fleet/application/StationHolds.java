package com.urbanmove.fleet.application;

import java.util.UUID;

/** Calls must run outside Fleet transactions. Retries reuse both identifiers. */
public interface StationHolds {
    record Hold(UUID orderId, UUID vehicleId, UUID originStationId, UUID destinationStationId, UUID evidenceId) {}
    void prepare(Hold hold);
    void abort(Hold hold, UUID abortId);
    void verify(Hold hold);
    UUID move(Hold hold, UUID intentId, String action);
}
