package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.*;
import com.urbanmove.fleet.domain.RelocationDecision;
import com.urbanmove.fleet.domain.RelocationDecision.*;
import com.urbanmove.fleet.domain.RelocationProposal;
import java.util.List;
import java.util.UUID;
import static com.urbanmove.fleet.domain.RelocationDecision.Phase.*;

public final class RelocationDecisions {
    public interface Store {
        void lock(UUID proposal);
        Attempt current(UUID proposal);
        boolean insert(Attempt attempt);
        boolean claim(UUID operation, UUID worker);
        void release(UUID operation, UUID worker);
        void phase(UUID operation, Phase phase, String error);
        void reserve(Order order, UUID operation);
        Order order(UUID id);
        List<RelocationDecision> due();
    }

    private final Store store;
    private final FleetStore fleet;
    private final StationHolds stations;
    private final RelocationProposals proposals;

    public RelocationDecisions(Store store, FleetStore fleet, StationHolds stations, RelocationProposals proposals) {
        this.store = store;
        this.fleet = fleet;
        this.stations = stations;
        this.proposals = proposals;
    }

    public Attempt decision(UUID id) {
        var current = store.current(id);
        return current != null && current.committed() ? current : null;
    }

    // Decision replays always return the original order, even after later commands.
    public Order originalOrder(RelocationDecision d) {
        return initialOrder(d, proposals.get(d.proposalId()));
    }

    private Order initialOrder(RelocationDecision d, RelocationProposal proposal) {
        var route = proposal.request();
        return new Order(d.proposalId(), d.vehicleId(), route.originStationId(), route.destinationStationId(),
                d.actor(), "RESERVED", 1, d.vehicleVersion() + 1);
    }

    public Order order(UUID id) {
        Order order = store.order(id);
        if (order == null) throw new Failure("NOT_FOUND", "Unknown relocation order");
        return order;
    }

    public Result<Attempt> decide(RelocationDecision request, UUID expectedId, long expectedVersion) {
        UUID id = request.proposalId();
        var proposal = proposals.get(id);
        if (!id.equals(expectedId) || expectedVersion != 1) {
            throw new Failure("STALE_VERSION", "Expected the original pending proposal");
        }
        Result<Attempt> start = fleet.atomic(() -> {
            store.lock(id);
            Attempt current = store.current(id);
            if (current != null) {
                if (!current.decision().equals(request)) throw conflict();
                return new Result<>(current, false);
            }
            boolean reject = request.reason() != null;
            if (!reject) eligible(request, proposal);
            var attempt = new Attempt(request, UUID.randomUUID(), UUID.randomUUID(), reject ? REJECTED : PREPARING, null);
            if (!store.insert(attempt)) throw conflict();
            return new Result<>(attempt, true);
        });
        if (start.value().committed()) return start;
        return resume(start.value(), proposal);
    }

    private Result<Attempt> resume(Attempt attempt, RelocationProposal proposal) {
        // An identical retry must not start a second remote request while the first is outstanding.
        UUID worker = UUID.randomUUID();
        if (!store.claim(attempt.operationId(), worker)) {
            var current = store.current(proposal.proposalId());
            if (current != null && current.operationId().equals(attempt.operationId()) && current.committed()) {
                return new Result<>(current, false);
            }
            throw new Failure("STATIONS_UNAVAILABLE", "Decision in progress. Retry the same request");
        }
        try {
            return coordinate(attempt, proposal);
        } finally {
            store.release(attempt.operationId(), worker);
        }
    }

    private Result<Attempt> coordinate(Attempt attempt, RelocationProposal proposal) {
        var d = attempt.decision();
        var route = proposal.request();
        var hold = new StationHolds.Hold(d.proposalId(), d.vehicleId(), route.originStationId(),
                route.destinationStationId(), d.evidenceId());
        Attempt pending = attempt;
        if (attempt.phase() == PREPARING) {
            try {
                stations.prepare(hold);
            } catch (Failure failure) {
                // A lost response is not proof of failure. Retain the durable intent for replay.
                if ("STATIONS_UNAVAILABLE".equals(failure.code())) throw failure;
                fleet.atomic(() -> {
                    var current = locked(attempt);
                    if (current.phase() == PREPARING) store.phase(attempt.operationId(), FAILED, failure.code());
                    return null;
                });
                throw failure;
            }
            var result = fleet.atomic(() -> finish(attempt, proposal));
            if (result.value().committed()) return result;
            pending = result.value();
        }
        // Only a committed ABORTING transition can trigger compensation.
        stations.abort(hold, pending.abortId());
        String error = pending.error();
        fleet.atomic(() -> {
            if (locked(attempt).phase() == ABORTING) store.phase(attempt.operationId(), FAILED, error);
            return null;
        });
        throw new Failure(error, "Vehicle changed during preparation. Station hold released");
    }

    private Attempt locked(Attempt expected) {
        UUID id = expected.decision().proposalId();
        store.lock(id);
        var current = store.current(id);
        if (current == null || !expected.operationId().equals(current.operationId())) throw conflict();
        return current;
    }

    private Result<Attempt> finish(Attempt attempt, RelocationProposal proposal) {
        var current = locked(attempt);
        if (current.phase() != PREPARING) return new Result<>(current, false);
        var d = attempt.decision();
        var op = attempt.operationId();
        fleet.lockOperation(op);
        Vehicle vehicle;
        try {
            vehicle = eligible(d, proposal);
        } catch (Failure changed) {
            store.phase(op, ABORTING, changed.code());
            return new Result<>(new Attempt(d, op, attempt.abortId(), ABORTING, changed.code()), false);
        }
        Vehicle assigned = vehicle.assign();
        fleet.insertAssignment(new Assignment(op, d.vehicleId(), null, "service:fleet"));
        fleet.updateVehicle(assigned);
        fleet.append(new VehicleHistory.ChangeRecord("VehicleAssigned", vehicle, assigned, op, null, "service:fleet", null));
        store.reserve(initialOrder(d, proposal), op);
        store.phase(op, ACCEPTED, null);
        return new Result<>(new Attempt(d, op, attempt.abortId(), ACCEPTED, null), true);
    }

    private Vehicle eligible(RelocationDecision d, RelocationProposal proposal) {
        var vehicle = fleet.lockVehicle(d.vehicleId()).orElseThrow(() -> new Failure("NOT_FOUND", "Unknown vehicle"));
        d.requireEligible(vehicle, fleet.activity(d.vehicleId()), proposal.request().vehicleType());
        return vehicle;
    }

    private static Failure conflict() {
        return new Failure("CONFLICT", "Decision or station evidence already bound");
    }

    public List<RelocationDecision> due() { return store.due(); }

    public void recover(RelocationDecision request) {
        var proposal = proposals.get(request.proposalId());
        Attempt attempt = store.current(request.proposalId());
        if (attempt != null && !attempt.committed() && request.equals(attempt.decision())) resume(attempt, proposal);
    }
}
