-- Append-only submission receipts. Decisions and vehicle claims are separate operations.
CREATE TABLE relocation_proposals (
    proposal_id UUID PRIMARY KEY,
    demand_window_id UUID NOT NULL,
    origin_station_id UUID NOT NULL,
    destination_station_id UUID NOT NULL,
    vehicle_type TEXT NOT NULL CHECK (vehicle_type IN ('BICYCLE', 'SCOOTER')),
    submitted_by TEXT NOT NULL,
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (origin_station_id <> destination_station_id),
    UNIQUE (demand_window_id, origin_station_id, destination_station_id, vehicle_type)
);
