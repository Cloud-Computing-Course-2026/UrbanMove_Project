package com.urbanmove.fleet.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

public final class Fleet {
    private Fleet() { }

    public enum VehicleType { BICYCLE, SCOOTER }
    public record Vehicle(UUID id, VehicleType vehicleType, String status, long version,
                          String model, String manufacturer, LocalDate purchaseDate, boolean pendingWithdrawal) {
        public Vehicle(UUID id, VehicleType vehicleType, String status, long version,
                       String model, String manufacturer, LocalDate purchaseDate) {
            this(id, vehicleType, status, version, model, manufacturer, purchaseDate, false);
        }

        public Vehicle(UUID id, VehicleType vehicleType, String status, long version) {
            this(id, vehicleType, status, version, null, null, null);
        }

        public Vehicle edit(Edit edit) {
            if (!"AVAILABLE".equals(status) && !"WITHDRAWN".equals(status)) {
                throw new Failure("CONFLICT", "Vehicle cannot be edited in its current state");
            }
            String nextModel = edit.model() == null ? model : edit.model();
            String nextMaker = edit.manufacturer() == null ? manufacturer : edit.manufacturer();
            LocalDate nextDate = edit.purchaseDate() == null ? purchaseDate : edit.purchaseDate();
            if (Objects.equals(model, nextModel) && Objects.equals(manufacturer, nextMaker)
                    && Objects.equals(purchaseDate, nextDate)) return this;
            return new Vehicle(id, vehicleType, status, version + 1, nextModel, nextMaker, nextDate);
        }

        public Vehicle withdraw(Activity activity) {
            if (activity.workOrderId() != null || activity.inTransfer() || pendingWithdrawal) {
                throw new Failure("CONFLICT", "Vehicle already has an intervention or transfer");
            }
            if ("AVAILABLE".equals(status) && !activity.assigned()) return transition("WITHDRAWN");
            if ("ASSIGNED".equals(status) && activity.assigned()) {
                return new Vehicle(id, vehicleType, status, version + 1, model, manufacturer, purchaseDate, true);
            }
            throw new Failure("CONFLICT", "Vehicle cannot be withdrawn in its current state");
        }

        public Vehicle returnToService(ReturnToService request, Activity activity) {
            if (!"WITHDRAWN".equals(status) || !request.workOrderId().equals(activity.workOrderId())
                    || activity.assigned() || activity.inTransfer() || activity.clearedForRetirement() != null) {
                throw new Failure("CONFLICT", "No matching intervention eligible for return");
            }
            return transition("AVAILABLE");
        }

        public Vehicle retire(Retirement request, Activity activity) {
            boolean eligible = switch (status) {
                case "AVAILABLE" -> activity.workOrderId() == null && request.workOrderId() == null;
                case "WITHDRAWN" -> request.workOrderId() != null
                        && request.workOrderId().equals(activity.workOrderId())
                        && request.workOrderId().equals(activity.clearedForRetirement());
                default -> false;
            };
            if (!eligible || activity.assigned() || activity.inTransfer()) {
                throw new Failure("CONFLICT", "Vehicle is not eligible for retirement");
            }
            return transition("RETIRED");
        }

        private Vehicle transition(String nextStatus) {
            return new Vehicle(id, vehicleType, nextStatus, version + 1, model, manufacturer, purchaseDate);
        }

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
            return transition("ASSIGNED");
        }

        public Vehicle release() {
            if (!"ASSIGNED".equals(status)) throw new Failure("CONFLICT", "Vehicle is not assigned");
            return transition(pendingWithdrawal ? "WITHDRAWN" : "AVAILABLE");
        }
    }

    public sealed interface Change permits Edit, Retirement, Withdrawal, ReturnToService { }

    public record Withdrawal(UUID workOrderId, String reason) implements Change {
        public Withdrawal {
            if (workOrderId == null || reason == null) throw new Failure("BAD_REQUEST", "Order and reason required");
            reason = text(reason, 500);
        }
    }

    public record ReturnToService(UUID workOrderId) implements Change {
        public ReturnToService {
            if (workOrderId == null) throw new Failure("BAD_REQUEST", "Order required");
        }
    }

    public record Edit(String model, String manufacturer, LocalDate purchaseDate) implements Change {
        public Edit {
            if (model == null && manufacturer == null && purchaseDate == null) {
                throw new Failure("BAD_REQUEST", "At least one field is required");
            }
            if (model != null) model = text(model, 120);
            if (manufacturer != null) manufacturer = text(manufacturer, 120);
        }
    }

    public record Retirement(String reason, UUID workOrderId) implements Change {
        public Retirement {
            if (reason == null) throw new Failure("BAD_REQUEST", "Retirement reason required");
            reason = text(reason, 500);
        }
    }

    private static String text(String value, int limit) {
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.indexOf(0) >= 0
                || normalized.codePointCount(0, normalized.length()) > limit) {
            throw new Failure("INVALID_CONTENT", "Invalid text length or content");
        }
        return normalized;
    }

    public record Activity(boolean assigned, boolean inTransfer, UUID workOrderId, UUID clearedForRetirement) { }

    public record Assignment(UUID operationId, UUID vehicleId, Instant releasedAt, String holder) {
        public Assignment(UUID operationId, UUID vehicleId, Instant releasedAt) {
            this(operationId, vehicleId, releasedAt, "local");
        }

        public void requireHolder(String actor) {
            if (holder == null || !holder.equals(actor)) {
                throw new Failure("FORBIDDEN", "Assignment outside caller scope");
            }
        }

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
