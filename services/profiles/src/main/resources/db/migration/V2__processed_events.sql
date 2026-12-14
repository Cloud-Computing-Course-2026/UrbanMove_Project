-- Idempotencia del consumidor: cada evento (por su eventId) se aplica una sola vez, aunque RabbitMQ lo
-- entregue varias veces (entrega "al menos una vez") o se reproduzca (como el replay de la P10).
CREATE TABLE processed_events (
    event_id     UUID PRIMARY KEY,
    event_type   VARCHAR(100)             NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
