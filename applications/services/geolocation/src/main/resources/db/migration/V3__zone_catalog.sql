-- Catálogo de zonas (US-03). Las zonas que ya existan quedan sin aparcamiento hasta que un ADMIN lo permita.
-- Si hay nombres repetidos, se para sin cambiar nada: decidir cuál sobra corresponde a una persona.
LOCK TABLE zones IN ACCESS EXCLUSIVE MODE;
DO $$
DECLARE
    repeated TEXT;
BEGIN
    SELECT string_agg(format('"%s" (%s)', name, ids), ', ' ORDER BY name) INTO repeated
    FROM (SELECT min(btrim(name)) AS name, string_agg(id::text, ', ' ORDER BY id) AS ids
          FROM zones GROUP BY lower(btrim(name)) HAVING count(*) > 1) AS duplicates;
    IF repeated IS NOT NULL THEN
        RAISE EXCEPTION 'V3 detenida: hay zonas con el mismo nombre: %', repeated
            USING HINT = 'Cambia el nombre de las repetidas y vuelve a arrancar Geolocalización. No se ha modificado nada.';
    END IF;
END $$;

ALTER TABLE zones ADD COLUMN parking_allowed BOOLEAN NOT NULL DEFAULT FALSE;
-- Sin distinguir mayúsculas ni espacios en los extremos.
CREATE UNIQUE INDEX zones_name_unique ON zones (lower(btrim(name)));
