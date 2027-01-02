package com.urbanmove.stations.domain;

import com.urbanmove.stations.domain.Relocation.*;
import static com.urbanmove.stations.domain.Relocation.Fault.*;
import static com.urbanmove.stations.domain.Relocation.Phase.*;
import java.util.UUID;

/** A single fenced transfer and both station balances at the same instant. */
public record Movement(Transfer transfer, Station origin, Station destination, Observation last) {
    public static Movement prepare(UUID order, UUID intent, Intent request, Station origin,
                                   Station destination, Observation last) {
        if (!origin.operational() || !destination.operational()) throw new Failure(CONFLICT);
        if (last == null) throw new Failure(UNAVAILABLE);
        if (last.kind() == Kind.DEPARTURE || !origin.id().equals(last.stationId())) throw new Failure(INVALID);
        var transfer = new Transfer(order, intent, request.vehicleId(), origin.id(), destination.id(), RESERVED, intent);
        return new Movement(transfer, origin.change(0, 0), destination.change(0, 1), last);
    }

    public boolean holdsSlot() {
        return transfer.phase() != SETTLED && transfer.phase() != ABORTED
                && !last.stationId().equals(destination.id());
    }

    public Movement command(Action action, UUID id) {
        Phase phase = transfer.phase();
        boolean atOrigin = last.stationId().equals(origin.id());
        boolean docked = last.kind() != Kind.DEPARTURE;
        if (phase == SETTLED || phase == ABORTED) throw new Failure(CONFLICT);
        Phase next = switch (action) {
            case AUTHORIZE_DEPARTURE -> {
                if (phase != RESERVED || !origin.operational() || !destination.operational()) {
                    throw new Failure(CONFLICT);
                }
                yield AUTHORIZED;
            }
            case STOP_DEPARTURE -> {
                if (phase == STOPPED) throw new Failure(CONFLICT);
                yield STOPPED;
            }
            case ABORT_PREPARATION -> {
                if (phase != RESERVED) throw new Failure(CONFLICT);
                yield ABORTED;
            }
            case SETTLE_ORIGIN, SETTLE_DESTINATION, SETTLE_OBSERVED -> {
                if (action == Action.SETTLE_OBSERVED && phase != STOPPED) throw new Failure(CONFLICT);
                if (!docked) throw new Failure(UNAVAILABLE);
                if ((action == Action.SETTLE_ORIGIN && !atOrigin)
                        || (action == Action.SETTLE_DESTINATION && atOrigin)) throw new Failure(INVALID);
                yield SETTLED;
            }
            default -> throw new Failure(CONFLICT);
        };
        boolean release = holdsSlot() && (next == SETTLED || next == ABORTED);
        return new Movement(transfer.advance(next, id), origin.change(0, 0),
                release ? destination.change(0, -1) : destination, last);
    }

    public Movement observe(Observation event) {
        if (event.kind() == Kind.DEPARTURE) {
            if (transfer.phase() != AUTHORIZED) throw new Failure(CONFLICT);
            if (!origin.id().equals(event.stationId())) throw new Failure(INVALID);
            return new Movement(transfer.advance(AWAY, transfer.latestEvidenceId()),
                    origin.change(-1, 0), destination, event);
        }
        if (event.kind() != Kind.ARRIVAL || last.kind() != Kind.DEPARTURE) throw new Failure(CONFLICT);
        boolean returned = origin.id().equals(event.stationId());
        if (!returned && !destination.id().equals(event.stationId())) throw new Failure(INVALID);
        Phase next = transfer.phase() == STOPPED ? STOPPED : returned ? RETURNED : ARRIVED;
        return new Movement(transfer.advance(next, transfer.latestEvidenceId()),
                returned ? origin.change(1, 0) : origin,
                returned ? destination : destination.change(1, -1), event);
    }
}
