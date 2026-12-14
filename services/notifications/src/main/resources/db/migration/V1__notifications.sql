CREATE TABLE IF NOT EXISTS notification_deliveries (
    id UUID PRIMARY KEY, event_id UUID NOT NULL, recipient_id UUID NOT NULL,
    channel VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0, UNIQUE (event_id, recipient_id, channel));
