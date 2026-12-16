package com.urbanmove.fleet.domain;

import java.time.Instant;
import java.util.UUID;

public final class Fleet {
    private Fleet() { }

    public enum VehicleType { BICYCLE, SCOOTER }
    public record Vehicle(UUID id, VehicleType vehicleType, String status, long version) {
        public static Vehicle register(UUID id, VehicleType type) {
            return new Vehicle(id, type, "AVAILABLE", 0);
        }

        public void requireType(VehicleType requested) {
            if (vehicleType != requested) {
                throw new Failure("CONFLICT", "Vehicle already registered with a different type");
            }
        }

        public Vehicle assign() {
            if (!"AVAILABLE".equals(status)) throw new Failure("CONFLICT", "Vehicle is not available");
            return new Vehicle(id, vehicleType, "ASSIGNED", version + 1);
        }

        public Vehicle release() {
            if (!"ASSIGNED".equals(status)) throw new Failure("CONFLICT", "Vehicle is not assigned");
            return new Vehicle(id, vehicleType, "AVAILABLE", version + 1);
        }
    }

    public record Assignment(UUID operationId, UUID vehicleId, Instant releasedAt) {
        public boolean released() { return releasedAt != null; }
        public String status() { return released() ? "RELEASED" : "ACTIVE"; }

        public void requireVehicle(UUID requested) {
            if (!vehicleId.equals(requested)) throw new Failure("CONFLICT", "Operation belongs to another vehicle");
        }
    }
    public record Result<T>(T value, boolean created) { }

    public static final class Failure extends RuntimeException {
        private final String code;
        public Failure(String code, String message) { super(message); this.code = code; }
        public String code() { return code; }
    }
}
