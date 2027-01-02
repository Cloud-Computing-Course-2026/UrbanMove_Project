package com.urbanmove.fleet.domain;

import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.RelocationDecision.Order;
import java.util.UUID;

public record RelocationCommand(UUID orderId, UUID commandId, UUID actor, long expectedVersion,
                                Action action, UUID evidenceId, String reason) {
    public enum Action { START, COMPLETE, CANCEL, RECONCILE }

    public RelocationCommand {
        if (action == null || (action == Action.CANCEL) != (reason != null)
                || (reason != null && (reason.isBlank() || reason.codePointCount(0, reason.length()) > 240
                        || reason.indexOf(0) >= 0))
                || (action == Action.START && evidenceId != null)
                || ((action == Action.COMPLETE || action == Action.RECONCILE) && evidenceId == null)) {
            throw new Failure("BAD_REQUEST", "Invalid relocation command");
        }
    }

    public void check(Order order) {
        if (order.version() != expectedVersion) throw new Failure("STALE_VERSION", "Order version changed");
        boolean allowed = switch (action) {
            case START -> order.state().equals("RESERVED");
            case COMPLETE -> order.state().equals("IN_TRANSIT");
            case CANCEL -> order.state().equals("RESERVED") || order.state().equals("IN_TRANSIT");
            case RECONCILE -> order.state().equals("RECONCILING");
        };
        if (!allowed) throw new Failure("CONFLICT", "Invalid order transition");
    }

    public String stationAction() {
        return switch (action) {
            case START -> "AUTHORIZE_DEPARTURE";
            case COMPLETE -> "SETTLE_DESTINATION";
            case CANCEL -> evidenceId == null ? "STOP_DEPARTURE" : "SETTLE_ORIGIN";
            case RECONCILE -> "SETTLE_OBSERVED";
        };
    }

    public String outcome(Order order, UUID station) {
        if (action == Action.START) return "IN_TRANSIT";
        boolean origin = order.originStationId().equals(station);
        boolean destination = order.destinationStationId().equals(station);
        if ((!origin && !destination) || (action == Action.COMPLETE && !destination)
                || (action == Action.CANCEL && evidenceId != null && !origin)) {
            throw new Failure("INVALID_CONTENT", "Unexpected station evidence");
        }
        if (action == Action.CANCEL && evidenceId == null) return "RECONCILING";
        return destination ? "COMPLETED" : "CANCELLED";
    }
}
