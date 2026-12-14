CREATE TABLE IF NOT EXISTS tariff_versions (
    id UUID PRIMARY KEY, vehicle_type VARCHAR(32) NOT NULL, currency CHAR(3) NOT NULL,
    unlock_fee NUMERIC(19,2) NOT NULL CHECK (unlock_fee >= 0),
    price_per_minute NUMERIC(19,2) NOT NULL CHECK (price_per_minute >= 0),
    effective_at TIMESTAMPTZ NOT NULL, UNIQUE (vehicle_type, currency, effective_at));
