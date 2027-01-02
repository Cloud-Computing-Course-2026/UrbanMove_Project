-- Datos de los viajes. Admiten null: las altas y las reservas no los tienen, y el destino, la duración y el coste
-- solo existen al terminar. Las filas anteriores siguen siendo válidas.
ALTER TABLE user_history_entries ADD COLUMN vehicle_id UUID;
ALTER TABLE user_history_entries ADD COLUMN vehicle_type VARCHAR(40);
-- Identificador de otro servicio: sin clave foránea (ADR-17).
ALTER TABLE user_history_entries ADD COLUMN reservation_id UUID;
ALTER TABLE user_history_entries ADD COLUMN origin_zone_id UUID;
ALTER TABLE user_history_entries ADD COLUMN destination_zone_id UUID;
ALTER TABLE user_history_entries ADD COLUMN duration_seconds BIGINT;
-- Estimación de Viajes, no un cobro.
ALTER TABLE user_history_entries ADD COLUMN preliminary_cost NUMERIC(12, 2);
ALTER TABLE user_history_entries ADD COLUMN currency VARCHAR(3);
