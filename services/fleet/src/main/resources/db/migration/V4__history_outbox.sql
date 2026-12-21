CREATE TABLE vehicle_history (
    vehicle_id UUID NOT NULL REFERENCES assets(id),
    version BIGINT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    operation TEXT NOT NULL,
    previous_status VARCHAR(32),
    status VARCHAR(32) NOT NULL,
    pending_withdrawal BOOLEAN NOT NULL,
    operation_id UUID,
    work_order_id UUID,
    actor TEXT,
    reason TEXT,
    PRIMARY KEY (vehicle_id, version)
);

-- Baselines have no synthetic registration, actor, previous state or outgoing event.
INSERT INTO vehicle_history(vehicle_id, version, occurred_at, operation, status, pending_withdrawal, work_order_id)
SELECT id, version, CURRENT_TIMESTAMP, 'BASELINE', status,
       status = 'ASSIGNED' AND work_order_id IS NOT NULL, work_order_id FROM assets;

CREATE TABLE fleet_outbox (
    event_id UUID PRIMARY KEY,
    vehicle_id UUID NOT NULL,
    version BIGINT NOT NULL,
    routing_key TEXT NOT NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    attempts INTEGER NOT NULL DEFAULT 0,
    lease UUID,
    sent_at TIMESTAMPTZ,
    UNIQUE (vehicle_id, version),
    FOREIGN KEY (vehicle_id, version) REFERENCES vehicle_history(vehicle_id, version)
);
CREATE INDEX fleet_outbox_due ON fleet_outbox(available_at, event_id) WHERE sent_at IS NULL;
