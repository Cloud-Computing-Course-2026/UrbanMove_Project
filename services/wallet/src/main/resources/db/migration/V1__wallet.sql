CREATE TABLE IF NOT EXISTS wallets (
    id UUID PRIMARY KEY, user_id UUID NOT NULL, currency CHAR(3) NOT NULL,
    UNIQUE (user_id, currency));
CREATE TABLE IF NOT EXISTS ledger_entries (
    id UUID PRIMARY KEY, wallet_id UUID NOT NULL REFERENCES wallets(id),
    operation_id UUID NOT NULL UNIQUE, amount NUMERIC(19,2) NOT NULL,
    entry_type VARCHAR(32) NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS holds (
    id UUID PRIMARY KEY, wallet_id UUID NOT NULL REFERENCES wallets(id),
    operation_id UUID NOT NULL UNIQUE, amount NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    status VARCHAR(32) NOT NULL);
