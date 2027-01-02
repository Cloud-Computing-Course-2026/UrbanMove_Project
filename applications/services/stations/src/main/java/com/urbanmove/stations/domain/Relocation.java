package com.urbanmove.stations.domain;

import java.time.Instant;
import java.util.UUID;

public final class Relocation {
    private Relocation() {}

    public enum Action {
        PREPARE, AUTHORIZE_DEPARTURE, STOP_DEPARTURE, ABORT_PREPARATION,
        SETTLE_ORIGIN, SETTLE_DESTINATION, SETTLE_OBSERVED
    }

    public record Intent(Action action, UUID vehicleId, UUID originStationId,
                         UUID destinationStationId, UUID preparationId) {}

    public record Receipt(UUID orderId, UUID evidenceId, UUID preparationId, Action action,
                          UUID vehicleId, UUID originStationId, UUID destinationStationId,
                          UUID stationId, long stationVersion, long destinationVersion,
                          boolean destinationHeld, Instant observedAt, Instant issuedAt) {}

    public record Result(boolean created, Receipt receipt) {}
    public record Evidence(boolean current, Receipt receipt) {}

    public enum Fault { MALFORMED, MISSING, CONFLICT, INVALID, UNAVAILABLE }

    public static final class Failure extends RuntimeException {
        public final Fault fault;
        public Failure(Fault fault) {
            super(fault.name());
            this.fault = fault;
        }
    }

    public record Station(UUID id, int capacity, int occupied, int held, long version, boolean operational) {
        public Station change(int occupancyDelta, int holdDelta) {
            int count = occupied + occupancyDelta;
            int reserved = held + holdDelta;
            if (count < 0 || reserved < 0 || (long) count + reserved > capacity) {
                throw new Failure(Fault.CONFLICT);
            }
            return new Station(id, capacity, count, reserved, version + 1, operational);
        }
    }

    public enum Phase { RESERVED, AUTHORIZED, STOPPED, AWAY, ARRIVED, RETURNED, ABORTED, SETTLED }

    public record Transfer(UUID orderId, UUID preparationId, UUID vehicleId, UUID originStationId,
                           UUID destinationStationId, Phase phase, UUID latestEvidenceId) {
        public Transfer advance(Phase next, UUID evidence) {
            return new Transfer(orderId, preparationId, vehicleId, originStationId,
                    destinationStationId, next, evidence);
        }
    }

    public enum Kind { BASELINE, DEPARTURE, ARRIVAL }

    public record Observation(UUID movementId, UUID vehicleId, UUID stationId, UUID preparationId,
                              Kind kind, long version, Instant observedAt) {}
}
