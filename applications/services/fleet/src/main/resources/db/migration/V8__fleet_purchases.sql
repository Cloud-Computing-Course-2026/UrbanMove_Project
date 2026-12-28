CREATE TABLE fleet_purchases (
    batch_id UUID PRIMARY KEY,
    supplier VARCHAR(120) NOT NULL,
    purchase_date DATE NOT NULL,
    currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    actor TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Original receipt values survive later administrative changes to assets.
CREATE TABLE fleet_purchase_items (
    vehicle_id UUID PRIMARY KEY REFERENCES assets(id),
    batch_id UUID NOT NULL REFERENCES fleet_purchases(batch_id),
    vehicle_type VARCHAR(32) NOT NULL CHECK (vehicle_type IN ('BICYCLE', 'SCOOTER')),
    model VARCHAR(120) NOT NULL,
    manufacturer VARCHAR(120) NOT NULL,
    unit_cost_minor BIGINT NOT NULL CHECK (unit_cost_minor BETWEEN 1 AND 1000000000000)
);
CREATE INDEX fleet_purchase_items_batch ON fleet_purchase_items(batch_id);
