CREATE SCHEMA IF NOT EXISTS analytics;
CREATE TABLE IF NOT EXISTS analytics.mart_snapshots (
    generation CHAR(64) NOT NULL, mart VARCHAR(20) NOT NULL CHECK (mart IN ('mobility','economy','maintenance')),
    payload JSONB NOT NULL, PRIMARY KEY (generation, mart));
CREATE TABLE IF NOT EXISTS analytics.active_generation (
    id INTEGER PRIMARY KEY CHECK (id = 1), generation CHAR(64) NOT NULL);
