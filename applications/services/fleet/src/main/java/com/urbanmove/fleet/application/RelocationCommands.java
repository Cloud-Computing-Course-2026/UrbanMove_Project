package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.*;
import com.urbanmove.fleet.domain.RelocationCommand;
import com.urbanmove.fleet.domain.RelocationCommand.Action;
import com.urbanmove.fleet.domain.RelocationDecision.Order;
import java.util.List;
import java.util.UUID;

/** Persist a fenced intent before any external effect. No transaction spans a Stations call. */
public final class RelocationCommands {
    public record Work(RelocationCommand command, UUID intent, UUID worker, String phase, Order receipt) {}
    public interface Store {
        void lock(UUID order);
        Work find(Order order, UUID command);
        boolean insert(RelocationCommand command, UUID intent);
        boolean claim(RelocationCommand command, UUID worker);
        void unlock(RelocationCommand command, UUID worker);
        void phase(RelocationCommand command, String phase);
        boolean matches(Order order, UUID operation);
        void commit(RelocationCommand command, Order next);
        List<RelocationCommand> due();
    }

    private final Store store;
    private final FleetStore fleet;
    private final RelocationDecisions.Store decisions;
    private final StationHolds stations;

    public RelocationCommands(Store store, FleetStore fleet, RelocationDecisions.Store decisions, StationHolds stations) {
        this.store = store;
        this.fleet = fleet;
        this.decisions = decisions;
        this.stations = stations;
    }

    public List<RelocationCommand> due() { return store.due(); }

    public Result<Order> apply(RelocationCommand command) {
        Work work = fleet.atomic(() -> begin(command));
        if (work.worker() == null) return new Result<>(work.receipt(), false);
        try {
            var decision = decisions.current(command.orderId());
            Order order = decisions.order(command.orderId());
            var hold = new StationHolds.Hold(order.orderId(), order.vehicleId(), order.originStationId(),
                    order.destinationStationId(), decision.decision().evidenceId());
            if (work.receipt() != null) {
                authorize(work, hold);
                return new Result<>(work.receipt(), false);
            }
            UUID endpoint = null;
            try {
                if (command.action() == Action.START) stations.verify(hold);
                else endpoint = stations.move(hold, work.intent(), command.stationAction());
            } catch (Failure failure) {
                // Only a definitive refusal permits a different command. Unknown outcomes must be retried.
                if (!failure.code().equals("STATIONS_UNAVAILABLE")) {
                    fleet.atomic(() -> {
                        owned(work);
                        store.phase(command, "FAILED");
                        return null;
                    });
                }
                throw failure;
            }
            String state = command.outcome(order, endpoint);
            Order next = fleet.atomic(() -> finish(work, state));
            if (command.action() == Action.START) authorize(work, hold);
            return new Result<>(next, true);
        } finally {
            store.unlock(command, work.worker());
        }
    }

    private Work begin(RelocationCommand command) {
        store.lock(command.orderId());
        Order order = decisions.order(command.orderId());
        if (order == null) throw new Failure("NOT_FOUND", "Unknown relocation order");
        if (!order.responsibleId().equals(command.actor())) throw new Failure("FORBIDDEN", "Wrong operator");
        Work prior = store.find(order, command.commandId());
        if (prior != null) {
            if (!prior.command().equals(command) || prior.phase().equals("FAILED")) throw conflict();
            if (prior.receipt() != null && !prior.phase().equals("AUTHORIZE")) {
                return new Work(command, prior.intent(), null, prior.phase(), prior.receipt());
            }
        } else {
            command.check(order);
            checkAssignment(order);
            UUID intent = command.evidenceId() == null ? UUID.randomUUID() : command.evidenceId();
            if (!store.insert(command, intent)) throw conflict();
            prior = new Work(command, intent, null, "PENDING", null);
        }
        UUID worker = UUID.randomUUID();
        if (!store.claim(command, worker)) throw new Failure("STATIONS_UNAVAILABLE", "Command in progress");
        return new Work(command, prior.intent(), worker, prior.phase(), prior.receipt());
    }

    private void authorize(Work work, StationHolds.Hold hold) {
        // START and its delivery intent are already durable. A retry must never increment the version again.
        try {
            stations.move(hold, work.intent(), work.command().stationAction());
        } catch (Failure failure) {
            throw new Failure("STATIONS_UNAVAILABLE", "Departure authorization pending");
        }
        fleet.atomic(() -> {
            owned(work);
            store.phase(work.command(), "DONE");
            return null;
        });
    }

    private Order owned(Work work) {
        var c = work.command();
        store.lock(c.orderId());
        Order order = decisions.order(c.orderId());
        Work current = store.find(order, c.commandId());
        if (!work.worker().equals(current.worker())) throw conflict();
        return order;
    }

    private Vehicle checkAssignment(Order order) {
        var attempt = decisions.current(order.orderId());
        UUID operation = attempt.operationId();
        fleet.lockOperation(operation);
        Vehicle vehicle = fleet.lockVehicle(order.vehicleId()).orElseThrow(RelocationCommands::conflict);
        Assignment claim = fleet.findAssignment(operation).orElseThrow(RelocationCommands::conflict);
        if (!attempt.committed() || claim.released() || !"service:fleet".equals(claim.holder())
                || !claim.vehicleId().equals(vehicle.id()) || !"ASSIGNED".equals(vehicle.status())
                || !store.matches(order, operation)) throw conflict();
        return vehicle;
    }

    private Order finish(Work work, String state) {
        var c = work.command();
        Order order = owned(work);
        c.check(order);
        Vehicle vehicle = checkAssignment(order);
        Vehicle result = vehicle;
        if (state.equals("COMPLETED") || state.equals("CANCELLED")) {
            UUID op = decisions.current(order.orderId()).operationId();
            result = vehicle.release();
            fleet.markReleased(op);
            fleet.updateVehicle(result);
            fleet.append(new VehicleHistory.ChangeRecord("VehicleReleased", vehicle, result, op,
                    fleet.activity(vehicle.id()).workOrderId(), "service:fleet", null));
        }
        Order next = new Order(order.orderId(), order.vehicleId(), order.originStationId(),
                order.destinationStationId(), order.responsibleId(), state, order.version() + 1, result.version());
        store.commit(c, next);
        return next;
    }

    private static Failure conflict() { return new Failure("CONFLICT", "Order, command or assignment conflict"); }
}
