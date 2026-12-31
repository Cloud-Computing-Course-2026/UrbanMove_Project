-- Outbox: el evento se guarda en la misma transacción que el cambio y se publica después.
-- Todavía no la usa nadie. Cada versión de una reserva genera como mucho un evento.
CREATE TABLE reservations_outbox (
    event_id UUID PRIMARY KEY,
    reservation_id UUID NOT NULL REFERENCES reservations (public_id),
    version BIGINT NOT NULL,
    routing_key TEXT NOT NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    attempts INTEGER NOT NULL DEFAULT 0,
    lease UUID,
    sent_at TIMESTAMPTZ,
    UNIQUE (reservation_id, version));
CREATE INDEX idx_reservations_outbox_due ON reservations_outbox (available_at, event_id) WHERE sent_at IS NULL;
