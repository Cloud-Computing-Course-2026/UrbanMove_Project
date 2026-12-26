ALTER TABLE fleet_outbox ADD COLUMN request_id UUID;
-- Recover an unambiguous correlation key for events created before tracing.
UPDATE fleet_outbox SET request_id = event_id;
ALTER TABLE fleet_outbox ALTER COLUMN request_id SET NOT NULL;
