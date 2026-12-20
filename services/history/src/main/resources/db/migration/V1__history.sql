-- Historial de usuario (ADR-22): una entrada por evento recibido, ordenada por el instante del hecho.
CREATE TABLE user_history_entries (
    event_id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    activity_type VARCHAR(40) NOT NULL,
    reference_id VARCHAR(64),
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL);
CREATE INDEX user_history_entries_user_idx ON user_history_entries (user_id, occurred_at DESC, event_id);

-- Eventos ya aplicados en cada proyección: una reentrega no se aplica dos veces.
-- La clave incluye la proyección porque el historial de vehículo procesará los mismos eventos.
CREATE TABLE processed_events (
    event_id UUID NOT NULL,
    projection VARCHAR(40) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (event_id, projection));
