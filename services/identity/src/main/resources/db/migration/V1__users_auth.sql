-- Credenciales de usuario del servicio de Identidad (BD urbanmove_identity).
-- Nombre de tabla segun docs/propiedad-datos.md. Ningun otro servicio lee ni escribe aqui.
CREATE TABLE users_auth (
    id            UUID         PRIMARY KEY,
    -- El email se guarda normalizado (sin espacios y en minusculas) desde la aplicacion.
    email         VARCHAR(254) NOT NULL,
    -- Hash BCrypt (60 caracteres); nunca la contrasena en claro.
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(20)  NOT NULL CHECK (role IN ('USER', 'MAINTENANCE', 'ADMIN')),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- La unicidad la garantiza la base de datos, tambien con peticiones simultaneas.
    CONSTRAINT users_auth_email_uk UNIQUE (email)
);
