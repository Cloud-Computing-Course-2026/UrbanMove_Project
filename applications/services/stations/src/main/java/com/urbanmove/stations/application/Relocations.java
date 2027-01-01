package com.urbanmove.stations.application;

import com.urbanmove.stations.domain.Movement;
import com.urbanmove.stations.domain.Relocation.*;
import static com.urbanmove.stations.domain.Relocation.Fault.*;
import java.time.Clock;
import java.util.UUID;

public class Relocations {
    private final StationStore store;
    private final Clock clock;

    public Relocations(StationStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public Evidence get(UUID order, UUID id) {
        var evidence = store.evidence(order, id);
        if (evidence == null) throw new Failure(MISSING);
        return evidence;
    }

    public Result apply(UUID order, UUID id, Intent intent) {
        if (intent == null || intent.action() == null || intent.vehicleId() == null
                || intent.originStationId() == null || intent.destinationStationId() == null
                || (intent.action() == Action.PREPARE) != (intent.preparationId() == null)) {
            throw new Failure(MALFORMED);
        }
        return store.transact(id, intent.vehicleId(), order, () -> {
            Receipt prior = store.receipt(id);
            if (prior != null) {
                if (!prior.orderId().equals(order) || prior.action() != intent.action()
                        || !prior.vehicleId().equals(intent.vehicleId())
                        || !prior.originStationId().equals(intent.originStationId())
                        || !prior.destinationStationId().equals(intent.destinationStationId())
                        || !prior.preparationId().equals(intent.action() == Action.PREPARE ? id : intent.preparationId())) {
                    throw new Failure(CONFLICT);
                }
                return new Result(false, prior);
            }
            if (intent.originStationId().equals(intent.destinationStationId())) throw new Failure(INVALID);
            Movement movement = transition(order, id, intent);
            var t = movement.transfer();
            var observed = movement.last();
            Station station = observed.stationId().equals(t.originStationId()) ? movement.origin() : movement.destination();
            var receipt = new Receipt(order, id, t.preparationId(), intent.action(), t.vehicleId(),
                    t.originStationId(), t.destinationStationId(), station.id(), station.version(),
                    movement.destination().version(), movement.holdsSlot(), observed.observedAt(), clock.instant());
            persist(movement);
            store.insert(receipt);
            return new Result(true, receipt);
        });
    }

    private Movement transition(UUID order, UUID id, Intent intent) {
        Transfer t = store.byOrder(order);
        if (intent.action() == Action.PREPARE) {
            if ((t != null && t.phase() != Phase.ABORTED) || store.active(intent.vehicleId()) != null) {
                throw new Failure(CONFLICT);
            }
            store.lockStations(intent.originStationId(), intent.destinationStationId());
            return Movement.prepare(order, id, intent, station(intent.originStationId()),
                    station(intent.destinationStationId()), store.latest(intent.vehicleId()));
        }
        if (t == null) throw new Failure(MISSING);
        if (!t.preparationId().equals(intent.preparationId())) throw new Failure(CONFLICT);
        if (!t.vehicleId().equals(intent.vehicleId()) || !t.originStationId().equals(intent.originStationId())
                || !t.destinationStationId().equals(intent.destinationStationId())) throw new Failure(INVALID);
        return load(t).command(intent.action(), id);
    }

    /** Internal port for trusted station observations. Never bound to the Fleet HTTP request. */
    public void observe(Observation event) {
        if (event == null || event.movementId() == null || event.vehicleId() == null || event.stationId() == null
                || event.kind() == null || event.observedAt() == null || event.observedAt().isAfter(clock.instant())
                || (event.kind() == Kind.BASELINE) != (event.preparationId() == null)) throw new Failure(INVALID);
        store.transact(event.movementId(), event.vehicleId(), null, () -> {
            var previous = store.observation(event.movementId());
            if (previous != null) {
                if (!previous.equals(event)) throw new Failure(CONFLICT);
                return null;
            }
            var last = store.latest(event.vehicleId());
            if (last == null) {
                if (event.kind() != Kind.BASELINE || event.version() != 1) throw new Failure(CONFLICT);
                store.lockStations(event.stationId(), event.stationId());
                // Bind a vehicle to an existing occupied slot without counting it twice.
                if (store.dockedCount(event.stationId()) >= station(event.stationId()).occupied()) {
                    throw new Failure(CONFLICT);
                }
            } else {
                if (event.version() != last.version() + 1 || event.observedAt().isBefore(last.observedAt())) {
                    throw new Failure(CONFLICT);
                }
                Transfer t = store.active(event.vehicleId());
                if (t == null || !t.preparationId().equals(event.preparationId())) throw new Failure(CONFLICT);
                if (event.kind() == Kind.DEPARTURE && t.phase() == Phase.AUTHORIZED) {
                    Receipt authorization = store.receipt(t.latestEvidenceId());
                    if (authorization == null || authorization.action() != Action.AUTHORIZE_DEPARTURE
                            || event.observedAt().isBefore(authorization.issuedAt())) throw new Failure(INVALID);
                }
                persist(load(t).observe(event));
            }
            store.insert(event);
            return null;
        });
    }

    private Station station(UUID id) {
        Station value = store.station(id);
        if (value == null) throw new Failure(MISSING);
        return value;
    }

    private Movement load(Transfer t) {
        store.lockStations(t.originStationId(), t.destinationStationId());
        var last = store.latest(t.vehicleId());
        if (last == null) throw new Failure(UNAVAILABLE);
        return new Movement(t, station(t.originStationId()), station(t.destinationStationId()), last);
    }

    private void persist(Movement movement) {
        store.save(movement.origin());
        store.save(movement.destination());
        store.save(movement.transfer());
    }
}
