ALTER TABLE assignments ADD COLUMN control_version BIGINT NOT NULL DEFAULT 0 CHECK (control_version >= 0);
UPDATE assignments SET control_version = 1 WHERE released_at IS NOT NULL;

CREATE TABLE assignment_handoffs (
    operation_id UUID PRIMARY KEY REFERENCES assignments(operation_id),
    handoff_id UUID NOT NULL UNIQUE CHECK (handoff_id <> operation_id),
    reservation_id UUID NOT NULL UNIQUE,
    ride_id UUID NOT NULL UNIQUE,
    opening_operation_id UUID NOT NULL UNIQUE
);

-- Immutable command receipts double as the private assignment audit.
CREATE TABLE handoff_receipts (
    operation_id UUID NOT NULL REFERENCES assignment_handoffs(operation_id),
    control_version BIGINT NOT NULL,
    expected_version BIGINT NOT NULL CHECK (expected_version = control_version - 1),
    phase TEXT NOT NULL,
    actor TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (operation_id, control_version),
    CHECK ((phase = 'PREPARED' AND control_version = 1 AND actor = 'service:reservations')
        OR (phase IN ('TRANSFERRED','ABORTED') AND control_version = 2 AND actor = 'service:rentals'))
);

-- Released assignments are terminal. Their version and timestamp never change again.
CREATE TABLE release_receipts (
    actor TEXT NOT NULL,
    request_key UUID NOT NULL,
    operation_id UUID NOT NULL REFERENCES assignments(operation_id),
    expected_version BIGINT NOT NULL,
    result_version BIGINT NOT NULL,
    PRIMARY KEY (actor, request_key),
    CHECK (result_version IN (expected_version, expected_version + 1))
);
