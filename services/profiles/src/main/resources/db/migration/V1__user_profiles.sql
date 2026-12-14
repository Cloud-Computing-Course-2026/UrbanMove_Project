-- Perfil de cada usuario. user_id es el mismo identificador que el sub del JWT de Identidad:
-- clave foránea LÓGICA (no hay FK real porque la tabla de usuarios está en otra base de datos).
-- No se guardan contraseñas ni hashes: eso es solo de Identidad.
CREATE TABLE user_profiles (
    user_id                  UUID PRIMARY KEY,
    contact_email            VARCHAR(254),
    display_name             VARCHAR(100),
    phone                    VARCHAR(20),
    preferred_contact_method VARCHAR(10),
    -- Sin CHECK: el grupo aún no ha decidido BIKE vs BICYCLE.
    preferred_vehicle_type   VARCHAR(20),
    status                   VARCHAR(12)              NOT NULL DEFAULT 'ACTIVE',
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    -- Baja lógica: la fila nunca se borra, solo se marca (issue #9).
    deactivated_at           TIMESTAMP WITH TIME ZONE,
    CONSTRAINT user_profiles_contact_method_ck CHECK (preferred_contact_method IN ('EMAIL', 'PHONE', 'PUSH')),
    CONSTRAINT user_profiles_status_ck CHECK (status IN ('ACTIVE', 'DEACTIVATED'))
);
