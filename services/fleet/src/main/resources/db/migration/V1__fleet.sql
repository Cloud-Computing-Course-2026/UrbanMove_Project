CREATE TABLE IF NOT EXISTS assets (
    id UUID PRIMARY KEY, vehicle_type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL, version BIGINT NOT NULL DEFAULT 0);
CREATE TABLE IF NOT EXISTS assignments (
    id UUID PRIMARY KEY, vehicle_id UUID NOT NULL REFERENCES assets(id),
    operation_id UUID NOT NULL UNIQUE, released_at TIMESTAMPTZ);
CREATE UNIQUE INDEX IF NOT EXISTS uq_current_assignment ON assignments(vehicle_id) WHERE released_at IS NULL;
CREATE TABLE IF NOT EXISTS fleet_operations (
    id UUID PRIMARY KEY, operation_type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL, payload JSONB NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP);
