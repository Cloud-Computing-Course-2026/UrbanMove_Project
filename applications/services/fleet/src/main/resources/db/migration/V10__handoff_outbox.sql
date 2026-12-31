-- Assignment control has its own version sequence. A handoff does not mutate an asset.
ALTER TABLE fleet_outbox
    ALTER COLUMN vehicle_id DROP NOT NULL,
    ALTER COLUMN version DROP NOT NULL,
    ADD COLUMN handoff_operation_id UUID,
    ADD COLUMN control_version BIGINT,
    ADD CONSTRAINT handoff_event_once UNIQUE (handoff_operation_id, control_version),
    ADD CONSTRAINT handoff_event_receipt FOREIGN KEY (handoff_operation_id, control_version)
        REFERENCES handoff_receipts(operation_id, control_version),
    ADD CONSTRAINT fleet_event_aggregate CHECK (
        (vehicle_id IS NOT NULL AND version IS NOT NULL
            AND handoff_operation_id IS NULL AND control_version IS NULL
            AND routing_key <> 'urbanmove.fleet.AssignmentHandoffChanged.v1')
        OR
        (vehicle_id IS NULL AND version IS NULL
            AND handoff_operation_id IS NOT NULL AND control_version IS NOT NULL
            AND routing_key = 'urbanmove.fleet.AssignmentHandoffChanged.v1')
    );
