ALTER TABLE relocation_orders
    DROP CONSTRAINT relocation_orders_state_check,
    DROP CONSTRAINT relocation_orders_version_check,
    ADD CHECK (state IN ('RESERVED','IN_TRANSIT','RECONCILING','COMPLETED','CANCELLED')),
    ADD CHECK (version >= 1);

CREATE TABLE relocation_commands (
    order_id UUID NOT NULL REFERENCES relocation_orders(order_id),
    command_id UUID NOT NULL,
    actor UUID NOT NULL,
    expected_version BIGINT NOT NULL CHECK (expected_version > 0),
    action TEXT NOT NULL CHECK (action IN ('START','CANCEL','COMPLETE','RECONCILE')),
    reason TEXT,
    evidence_id UUID UNIQUE,
    station_intent UUID NOT NULL UNIQUE,
    phase TEXT NOT NULL CHECK (phase IN ('PENDING','AUTHORIZE','DONE','FAILED','SUPPRESSED')),
    result_state TEXT,
    vehicle_version BIGINT,
    worker UUID,
    lease_until TIMESTAMPTZ,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    committed_at TIMESTAMPTZ,
    retry_at TIMESTAMPTZ NOT NULL DEFAULT now() + interval '1 minute',
    PRIMARY KEY (order_id, command_id),
    CHECK ((phase IN ('DONE','AUTHORIZE','SUPPRESSED')) = (result_state IS NOT NULL)),
    CHECK ((action='CANCEL') = (reason IS NOT NULL)),
    CHECK (evidence_id IS NULL OR evidence_id=station_intent)
);
CREATE UNIQUE INDEX relocation_inflight ON relocation_commands(order_id) WHERE phase IN ('PENDING','AUTHORIZE');
CREATE UNIQUE INDEX relocation_transition_once ON relocation_commands(order_id,expected_version) WHERE result_state IS NOT NULL;
CREATE INDEX relocation_retry ON relocation_commands(retry_at) WHERE phase IN ('PENDING','AUTHORIZE');

ALTER TABLE fleet_outbox DROP CONSTRAINT fleet_event_aggregate,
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
            AND routing_key IN ('urbanmove.fleet.relocation.RelocationOrderCreated.v1',
              'urbanmove.fleet.relocation.RelocationOrderChanged.v1','urbanmove.fleet.relocation.RelocationOrderCompleted.v1'))
    );
