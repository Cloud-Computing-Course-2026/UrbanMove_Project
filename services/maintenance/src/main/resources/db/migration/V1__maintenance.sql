CREATE TABLE IF NOT EXISTS incidents (
    id UUID PRIMARY KEY, vehicle_id UUID NOT NULL, description TEXT NOT NULL,
    reported_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS maintenance_orders (
    id UUID PRIMARY KEY, vehicle_id UUID NOT NULL, incident_id UUID REFERENCES incidents(id),
    operation_id UUID NOT NULL UNIQUE, status VARCHAR(32) NOT NULL);
