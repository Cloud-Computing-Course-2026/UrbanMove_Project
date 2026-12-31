-- Ciclo de vida del ADR-14. El servicio nunca ha creado reservas (la API responde 501), así que las filas que haya
-- se insertaron a mano y sus identificadores pueden no ser UUID. No se convierten ni se borran: se revisan antes.
LOCK TABLE reservations IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM reservations) THEN
        RAISE EXCEPTION 'V2 detenida: la tabla reservations tiene filas'
            USING HINT = 'Haz una copia, revisa esas filas y vacía la tabla antes de volver a arrancar Reservas.';
    END IF;
END $$;

-- vehicles deja de usarse: Flota es la única autoridad y sus identificadores son UUID (BIKE-001 no lo es).
ALTER TABLE reservations DROP CONSTRAINT fk_reservation_vehicle;
DROP INDEX uq_active_reservation_resource;
DROP INDEX uq_active_user_reservation;
DROP INDEX idx_reservations_user;

ALTER TABLE reservations RENAME COLUMN resource_id TO vehicle_id;
ALTER TABLE reservations
    ALTER COLUMN user_id TYPE UUID USING user_id::uuid,
    ALTER COLUMN vehicle_id TYPE UUID USING vehicle_id::uuid,
    ALTER COLUMN correlation_id TYPE UUID USING correlation_id::uuid,
    ALTER COLUMN correlation_id SET NOT NULL,
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN expires_at TYPE TIMESTAMPTZ USING expires_at AT TIME ZONE 'UTC',
    ALTER COLUMN confirmed_at TYPE TIMESTAMPTZ USING confirmed_at AT TIME ZONE 'UTC',
    ALTER COLUMN cancelled_at TYPE TIMESTAMPTZ USING cancelled_at AT TIME ZONE 'UTC',
    -- id sigue siendo la clave interna; public_id es el único que sale del servicio.
    ADD COLUMN public_id UUID NOT NULL CONSTRAINT uq_reservations_public_id UNIQUE,
    ADD COLUMN idempotency_key UUID NOT NULL,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN vehicle_assigned_at TIMESTAMPTZ,
    ADD CONSTRAINT uq_reservations_idempotency_key UNIQUE (user_id, idempotency_key),
    ADD CONSTRAINT ck_reservations_status
        CHECK (status IN ('PENDING', 'CONFIRMED', 'STARTING', 'CONSUMED', 'CANCELLED', 'EXPIRED')),
    ADD CONSTRAINT ck_reservations_expiry CHECK (expires_at > created_at),
    ADD CONSTRAINT ck_reservations_assigned
        CHECK (status NOT IN ('CONFIRMED', 'STARTING', 'CONSUMED') OR vehicle_assigned_at IS NOT NULL),
    ADD CONSTRAINT ck_reservations_cancelled
        CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL)
            AND (status = 'CANCELLED') = (cancellation_reason IS NOT NULL));

-- Una reserva activa por vehículo y por usuario, también con varias réplicas del servicio.
CREATE UNIQUE INDEX uq_reservations_active_vehicle ON reservations (vehicle_id)
    WHERE status IN ('PENDING', 'CONFIRMED', 'STARTING');
CREATE UNIQUE INDEX uq_reservations_active_user ON reservations (user_id)
    WHERE status IN ('PENDING', 'CONFIRMED', 'STARTING');

-- Asignación pedida a Flota. operation_id se guarda antes de llamar, para poder repetir la misma operación.
-- Flota v3 exige repetir la liberación con el mismo If-Match (control_tag, su ETag) y la misma Idempotency-Key
-- (release_key). La clave se guarda al decidir liberar; la etiqueta puede faltar si se perdió la respuesta al asignar.
CREATE TABLE fleet_assignments (
    operation_id UUID PRIMARY KEY,
    reservation_id UUID NOT NULL UNIQUE REFERENCES reservations (public_id),
    phase VARCHAR(20) NOT NULL
        CHECK (phase IN ('REQUESTED', 'ASSIGNED', 'RELEASE_PENDING', 'CLOSED', 'NEEDS_REVIEW')),
    version BIGINT NOT NULL,
    control_tag TEXT CONSTRAINT ck_fleet_assignments_control_tag
        CHECK (phase <> 'ASSIGNED' OR control_tag IS NOT NULL),
    release_key UUID UNIQUE CONSTRAINT ck_fleet_assignments_release_key
        CHECK (phase <> 'RELEASE_PENDING' OR release_key IS NOT NULL),
    attempts INTEGER NOT NULL CHECK (attempts >= 0),
    next_action_at TIMESTAMPTZ,
    CONSTRAINT ck_fleet_assignments_next_action
        CHECK ((phase IN ('REQUESTED', 'RELEASE_PENDING')) = (next_action_at IS NOT NULL)));
CREATE INDEX idx_fleet_assignments_due ON fleet_assignments (next_action_at) WHERE next_action_at IS NOT NULL;
