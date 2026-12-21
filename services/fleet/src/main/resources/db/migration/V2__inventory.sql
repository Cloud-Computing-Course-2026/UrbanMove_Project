-- Existing assets retain their version and have unknown metadata until edited.
ALTER TABLE assets
    ADD COLUMN model VARCHAR(120),
    ADD COLUMN manufacturer VARCHAR(120),
    ADD COLUMN purchase_date DATE,
    ADD COLUMN transfer_id UUID,
    ADD COLUMN work_order_id UUID,
    ADD COLUMN retirement_clearance UUID,
    ADD CONSTRAINT clearance_matches_order CHECK (retirement_clearance IS NULL OR
        (work_order_id IS NOT NULL AND work_order_id = retirement_clearance));

-- Do not reinterpret legacy fleet_operations rows. Only successful F03 requests are replayable.
CREATE TABLE inventory_changes (
    actor TEXT NOT NULL,
    request_key UUID NOT NULL,
    vehicle_id UUID NOT NULL REFERENCES assets(id),
    action VARCHAR(16) NOT NULL CHECK (action IN ('EDIT', 'RETIRE')),
    expected_version BIGINT NOT NULL,
    request_body JSONB NOT NULL,
    result JSONB NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (actor, request_key)
);
CREATE INDEX inventory_changes_by_vehicle ON inventory_changes(vehicle_id, recorded_at);
