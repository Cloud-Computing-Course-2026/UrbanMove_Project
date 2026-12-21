CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- Tabla de Recursos / Vehículos (proyección local de disponibilidad y bloqueo en reservas)
-- 9 estados oficiales: AVAILABLE, RESERVED, IN_USE, LOW_BATTERY, WITHDRAWN, CHARGING, REPAIRING, READY_FOR_SERVICE, RETIRED
CREATE TABLE IF NOT EXISTS vehicles (
    id VARCHAR(64) PRIMARY KEY,
    resource_type VARCHAR(20) NOT NULL, -- BIKE, SCOOTER
    status VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE',
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITHOUT TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- Tabla de Reservas
-- Estados oficiales: PENDING, CONFIRMED, CANCELLED, EXPIRED
CREATE TABLE IF NOT EXISTS reservations (
    id BIGSERIAL PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    resource_id VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL, -- PENDING, CONFIRMED, CANCELLED, EXPIRED
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    confirmed_at TIMESTAMP WITHOUT TIME ZONE,
    cancelled_at TIMESTAMP WITHOUT TIME ZONE,
    cancellation_reason VARCHAR(255),
    correlation_id VARCHAR(64),
    CONSTRAINT fk_reservation_vehicle FOREIGN KEY (resource_id) REFERENCES vehicles(id)
);

-- Control de Concurrencia Crítico 1:
-- Garantiza que NUNCA pueda existir más de una reserva activa (PENDING) sobre el mismo vehículo.
CREATE UNIQUE INDEX IF NOT EXISTS uq_active_reservation_resource
ON reservations (resource_id)
WHERE status = 'PENDING';

-- Criterio de Aceptación Crítico 2:
-- "Un usuario no puede tener más de una reserva activa a la vez"
CREATE UNIQUE INDEX IF NOT EXISTS uq_active_user_reservation
ON reservations (user_id)
WHERE status = 'PENDING';

-- Índices de consulta y proceso de expiración
CREATE INDEX IF NOT EXISTS idx_reservations_status_expires
ON reservations (status, expires_at);

CREATE INDEX IF NOT EXISTS idx_reservations_user
ON reservations (user_id);

-- Semilla inicial de flota para pruebas y entorno de desarrollo
INSERT INTO vehicles (id, resource_type, status, version, created_at, updated_at)
VALUES
    ('BIKE-001', 'BIKE', 'AVAILABLE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('BIKE-002', 'BIKE', 'AVAILABLE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('SCOOTER-001', 'SCOOTER', 'AVAILABLE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('SCOOTER-002', 'SCOOTER', 'AVAILABLE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('SCOOTER-003', 'SCOOTER', 'LOW_BATTERY', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('BIKE-003', 'BIKE', 'REPAIRING', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (id) DO NOTHING;
