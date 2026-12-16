package com.urbanmove.fleet.domain;

import java.time.Instant;
import java.util.UUID;

public final class Fleet {
    private Fleet() { }

    public enum VehicleType { BICYCLE, SCOOTER }
    public record Vehicle(UUID id, VehicleType vehicleType, String status, long version) { }
    public record Assignment(UUID operationId, UUID vehicleId, Instant releasedAt) {
        public String status() { return releasedAt == null ? "ACTIVE" : "RELEASED"; }
    }
    public record Result<T>(T value, boolean created) { }

    public static final class Failure extends RuntimeException {
        private final String code;
        public Failure(String code, String message) { super(message); this.code = code; }
        public String code() { return code; }
    }
}
