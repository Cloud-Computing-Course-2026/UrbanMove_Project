CREATE TABLE IF NOT EXISTS stations (
    id UUID PRIMARY KEY, name TEXT NOT NULL, capacity INTEGER NOT NULL CHECK (capacity >= 0),
    occupied INTEGER NOT NULL DEFAULT 0 CHECK (occupied >= 0 AND occupied <= capacity));
