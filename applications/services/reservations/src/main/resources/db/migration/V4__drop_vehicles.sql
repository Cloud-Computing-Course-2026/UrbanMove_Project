-- vehicles no se usa desde la V2: la autoridad es Flota (ADR-14). Solo debería tener los seis ejemplos de la V1.
-- Si hay otros, alguien los insertó a mano: no se borran, se revisan antes.
LOCK TABLE vehicles IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM vehicles WHERE id NOT IN
            ('BIKE-001', 'BIKE-002', 'BIKE-003', 'SCOOTER-001', 'SCOOTER-002', 'SCOOTER-003')) THEN
        RAISE EXCEPTION 'V4 detenida: la tabla vehicles tiene filas que no son los ejemplos'
            USING HINT = 'Haz una copia, revisa esas filas y bórralas antes de volver a arrancar Reservas.';
    END IF;
END $$;

-- Sin CASCADE: si algo dependiera de la tabla, la migración fallaría en lugar de borrarlo.
DROP TABLE vehicles;
