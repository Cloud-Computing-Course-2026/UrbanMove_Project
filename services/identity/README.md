# Microservicio de Identidad (`identity`)

Microservicio transaccional desarrollado en **Java 17 con Spring Boot 3.5 y Maven**. Puerto **8100**.
Base de datos aislada: `urbanmove_identity` en PostgreSQL (tabla `users_auth`, migraciones Flyway en
`src/main/resources/db/migration`). Decisión de persistencia: [borrador de ADR](docs/adr-borrador-persistencia-identidad.md).

### Responsabilidad
- Autenticación, JWT, roles de usuario, registro y verificación de identidad.

### Variables de entorno
| Variable | Uso | Por defecto |
| --- | --- | --- |
| `PORT` | Puerto HTTP | `8100` |
| `JWT_SECRET` | Clave HMAC de los JWT (mínimo 32 bytes). **Obligatoria** | — |
| `IDENTITY_ADMIN_EMAIL` / `IDENTITY_ADMIN_PASSWORD` | Administrador inicial (opcional, a la vez) | — |
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | PostgreSQL `urbanmove_identity` | H2 en fichero `./data/identity` |

### Pruebas
`./mvnw verify` (H2). Contra PostgreSQL real: definir `TEST_DB_URL`, `TEST_DB_USER` y `TEST_DB_PASSWORD`
(las pruebas escriben en la base de datos: usar una dedicada). Peticiones manuales en `http/identity.http`.
