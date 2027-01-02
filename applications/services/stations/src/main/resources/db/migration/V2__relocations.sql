ALTER TABLE stations
    ADD COLUMN held INTEGER NOT NULL DEFAULT 0 CHECK (held >= 0),
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    ADD COLUMN operational BOOLEAN NOT NULL DEFAULT TRUE,
    ADD CONSTRAINT station_capacity_with_holds CHECK (held <= capacity - occupied);

CREATE TABLE station_transfers (
    order_id UUID PRIMARY KEY,
    preparation_id UUID NOT NULL UNIQUE,
    vehicle_id UUID NOT NULL,
    origin_station_id UUID NOT NULL REFERENCES stations(id),
    destination_station_id UUID NOT NULL REFERENCES stations(id),
    phase TEXT NOT NULL CHECK (phase IN ('RESERVED', 'AUTHORIZED', 'STOPPED', 'AWAY',
                                         'ARRIVED', 'RETURNED', 'ABORTED', 'SETTLED')),
    latest_evidence_id UUID,
    CHECK (origin_station_id <> destination_station_id)
);

CREATE UNIQUE INDEX one_active_station_transfer ON station_transfers(vehicle_id)
    WHERE phase NOT IN ('ABORTED', 'SETTLED');

-- Retain Instant.toString() in UTC to avoid rounding nanoseconds on replay.
-- Version, not wall time, orders the observations for each vehicle.
CREATE TABLE station_observations (
    movement_id UUID PRIMARY KEY,
    vehicle_id UUID NOT NULL,
    station_id UUID NOT NULL REFERENCES stations(id),
    preparation_id UUID,
    kind TEXT NOT NULL CHECK (kind IN ('BASELINE', 'DEPARTURE', 'ARRIVAL')),
    version BIGINT NOT NULL CHECK (version > 0),
    observed_at TEXT NOT NULL,
    CHECK ((kind = 'BASELINE') = (preparation_id IS NULL)),
    UNIQUE (vehicle_id, version)
);
CREATE INDEX station_docking_candidates ON station_observations(station_id, vehicle_id)
    WHERE kind <> 'DEPARTURE';

-- Receipts survive replacement of an aborted preparation for the same order.
CREATE TABLE station_receipts (
    evidence_id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES station_transfers(order_id) DEFERRABLE INITIALLY DEFERRED,
    preparation_id UUID NOT NULL,
    action TEXT NOT NULL CHECK (action IN ('PREPARE', 'AUTHORIZE_DEPARTURE', 'STOP_DEPARTURE',
        'ABORT_PREPARATION', 'SETTLE_ORIGIN', 'SETTLE_DESTINATION', 'SETTLE_OBSERVED')),
    vehicle_id UUID NOT NULL,
    origin_station_id UUID NOT NULL REFERENCES stations(id),
    destination_station_id UUID NOT NULL REFERENCES stations(id),
    station_id UUID NOT NULL REFERENCES stations(id),
    station_version BIGINT NOT NULL CHECK (station_version >= 0),
    destination_version BIGINT NOT NULL CHECK (destination_version >= 0),
    destination_held BOOLEAN NOT NULL,
    observed_at TEXT NOT NULL,
    issued_at TEXT NOT NULL,
    CHECK (station_id IN (origin_station_id, destination_station_id)),
    CHECK ((action = 'PREPARE') = (preparation_id = evidence_id))
);
