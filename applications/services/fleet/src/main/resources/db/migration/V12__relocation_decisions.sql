CREATE TABLE relocation_decisions (
    operation_id UUID PRIMARY KEY,
    proposal_id UUID NOT NULL REFERENCES relocation_proposals(proposal_id),
    actor UUID NOT NULL,
    vehicle_id UUID,
    vehicle_version BIGINT CHECK (vehicle_version >= 0),
    evidence_id UUID UNIQUE,
    abort_id UUID NOT NULL UNIQUE,
    reason TEXT,
    phase TEXT NOT NULL CHECK (phase IN ('PREPARING','ABORTING','FAILED','ACCEPTED','REJECTED')),
    error_code TEXT,
    worker UUID,
    lease_until TIMESTAMPTZ,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT current_timestamp,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT current_timestamp,
    CHECK ((phase = 'REJECTED' AND reason IS NOT NULL AND vehicle_id IS NULL
            AND evidence_id IS NULL AND vehicle_version IS NULL)
        OR (phase <> 'REJECTED' AND reason IS NULL AND vehicle_id IS NOT NULL
            AND evidence_id IS NOT NULL AND vehicle_version IS NOT NULL))
);
CREATE UNIQUE INDEX relocation_current_decision ON relocation_decisions(proposal_id) WHERE phase <> 'FAILED';
CREATE INDEX relocation_recovery ON relocation_decisions(changed_at) WHERE phase IN ('PREPARING','ABORTING');

CREATE TABLE relocation_orders (
    order_id UUID PRIMARY KEY REFERENCES relocation_proposals(proposal_id),
    operation_id UUID UNIQUE NOT NULL REFERENCES assignments(operation_id),
    vehicle_id UUID NOT NULL REFERENCES assets(id),
    responsible_id UUID NOT NULL,
    state TEXT NOT NULL CHECK (state = 'RESERVED'),
    version BIGINT NOT NULL CHECK (version = 1),
    vehicle_version BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT current_timestamp
);

ALTER TABLE fleet_outbox DROP CONSTRAINT fleet_event_aggregate,
    ADD COLUMN relocation_order_id UUID REFERENCES relocation_orders(order_id),
    ADD COLUMN relocation_version BIGINT,
    ADD CONSTRAINT relocation_event_once UNIQUE (relocation_order_id, relocation_version),
    ADD CONSTRAINT fleet_event_aggregate CHECK (
        (relocation_order_id IS NULL AND relocation_version IS NULL AND routing_key NOT LIKE 'urbanmove.fleet.relocation.%'
        AND ((vehicle_id IS NOT NULL AND version IS NOT NULL
            AND handoff_operation_id IS NULL AND control_version IS NULL
            AND routing_key <> 'urbanmove.fleet.AssignmentHandoffChanged.v1')
        OR (vehicle_id IS NULL AND version IS NULL
            AND handoff_operation_id IS NOT NULL AND control_version IS NOT NULL
            AND routing_key = 'urbanmove.fleet.AssignmentHandoffChanged.v1')))
        OR (relocation_order_id IS NOT NULL AND relocation_version IS NOT NULL
            AND vehicle_id IS NULL AND version IS NULL AND handoff_operation_id IS NULL AND control_version IS NULL
            AND routing_key = 'urbanmove.fleet.relocation.RelocationOrderCreated.v1')
    );
