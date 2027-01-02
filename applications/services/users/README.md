# Microservicio de Identidad (`identity`)

Microservicio transaccional desarrollado en **Java 17 con Spring Boot 3.5 y Maven**. Puerto **8100**.
Base canónica aislada: `urbanmove_users` en PostgreSQL (tabla `users_auth`, migraciones Flyway en
`src/main/resources/db/migration`). Detalle de implementación en la [nota de persistencia](docs/persistencia-identidad.md). Las decisiones se consultan en el [registro ADR común](../../../docs/adr/README.md).

### Responsabilidad
- Autenticación, JWT, roles de usuario, registro y verificación de identidad.

### API
| Método y ruta | Respuestas |
| --- | --- |
| `POST /auth/register` `{email, password}` | 201 `{userId, email, role}` · 400 · 409 email ya registrado |
| `POST /auth/login` `{email, password}` | 200 `{accessToken, refreshToken, tokenType, expiresIn}` · 400 · 401 credenciales inválidas (mismo mensaje exista o no el email) |
| `POST /auth/refresh` `{refreshToken}` | 200 par de tokens nuevo (rotación) · 400 · 401 sesión inválida, caducada o reutilizada |
| `POST /auth/logout` `{refreshToken}` | 204 (idempotente) · 400 |
| `GET /auth/verify` (`Authorization: Bearer`) | 200 `{userId, email, role}` · 401 |
| `POST /auth/token` `grant_type=client_credentials` (`Authorization: Basic`) | 200 `{access_token, token_type, expires_in, scope}` · 400 · 401. Solo para servicios |
| `POST /admin/users` `{email, password, role}` (token de ADMIN) | 201 · 400 · 401 · 403 no es ADMIN · 409 |

Los errores son JSON `application/problem+json` (RFC 9457) con `status`, `detail`, `correlationId` y, si falla la
validación, `errors[]` con campo y motivo (nunca el valor enviado). Los 401 llevan `WWW-Authenticate: Bearer`.

### Tokens
El [contrato del token](docs/contrato-token.md) define emisor, audiencia y permisos. Los de cada rol están en `Role`, los de
cada servicio en `ServiceAccount` y la lista de `aud` en `TokenAudience`.

### Sesiones
- Access token JWT de 15 min (`IDENTITY_ACCESS_TOKEN_TTL`) y refresh token opaco de 7 días
  (`IDENTITY_REFRESH_TOKEN_TTL`), guardado solo como hash SHA-256 en `refresh_tokens`.
- Cada `/auth/refresh` rota el refresh token. Si vuelve a aparecer uno ya rotado, se revocan todas las
  sesiones del usuario (detección de robo). `/auth/logout` revoca el refresh token; el access token no se
  puede revocar y caduca solo, por eso es corto.

### Observabilidad
- `X-Correlation-ID`: se reutiliza si llega (o se genera), se devuelve en la respuesta y va en logs, errores y eventos.
- Logs en JSON (formato logstash), una línea por petición (`http_request`) sin cuerpos ni cabeceras.
- `/actuator/health` (y `/liveness`, `/readiness`) y `/actuator/prometheus` con `identity_registrations_total`,
  `identity_logins_total{result}`, `identity_service_tokens_total{result}`, `identity_events_total{result}` e `identity_outbox_pending`.

### Contrato, Docker y CI
- Contrato OpenAPI en `src/main/resources/static/openapi.yaml`, servido en `GET /openapi.yaml`.
- `docker compose up -d identity-service` (desde la raíz) con un `.env` copiado de `.env.example`. El compose no
  trae contraseñas por defecto: sin `.env` no arrancan ni PostgreSQL ni los servicios.
- En Docker, Actuator escucha en `MANAGEMENT_PORT=8180`, que no se publica: métricas y health solo dentro
  de la red interna (`http://identity-service:8180/actuator/prometheus`).
- CI (`.github/workflows/identity.yml`): Checkstyle, tests con H2 y con PostgreSQL y RabbitMQ reales,
  validación del compose, imagen Docker y jar como artefacto.

### Variables de entorno
| Variable | Uso | Por defecto |
| --- | --- | --- |
| `PORT` | Puerto HTTP | `8100` |
| `JWT_SECRET` | Clave HMAC de los JWT (mínimo 32 bytes). **Obligatoria** | — |
| `JWT_ISSUER` | Emisor de los tokens, distinto en cada entorno. **Obligatoria** | — (`urbanmove-local` en Compose) |
| `RESERVATIONS_CLIENT_ID` / `RESERVATIONS_CLIENT_SECRET` | Credenciales de Reservas para `/auth/token` (secreto de 32 bytes o más) | `reservations` / desactivado |
| `FLEET_CLIENT_SECRET` | F12 client `fleet` for `/auth/token`. Use a separate random secret of at least 32 bytes. Only grants `geolocation.membership.read` for `geolocation`. | Disabled when blank |
| `RELOCATION_DEMAND_CLIENT_SECRET` | [F10](docs/f10/README.md) demand reader for Analytics | Disabled when blank |
| `RELOCATION_PROPOSAL_CLIENT_SECRET` | F10 proposal submission to Fleet | Disabled when blank |
| `FLEET_RELOCATION_CLIENT_SECRET` | F10 occupancy management at Stations | Disabled when blank |
| `RENTALS_CLIENT_ID` / `RENTALS_CLIENT_SECRET` | Lo mismo para Viajes. Su token vale para Flota y para comprobar el aparcamiento en Geolocalización | `rentals` / desactivado |
| `IDENTITY_ADMIN_EMAIL` / `IDENTITY_ADMIN_PASSWORD` | Administrador inicial (opcional, a la vez) | — |
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | PostgreSQL `urbanmove_users` | H2 en fichero `./data/identity` |
| `IDENTITY_EVENTS_ENABLED` | Enviar eventos de la outbox a RabbitMQ | `false` (quedan pendientes en `outbox_events`) |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` / `RABBITMQ_USER` / `RABBITMQ_PASSWORD` | Broker de eventos | `localhost:5672`, sin usuario ni contraseña |

### Eventos publicados
| Evento | Routing key (exchange topic `urbanmove.events`) | Contrato |
| --- | --- | --- |
| `UserRegistered` | `UserRegistered` | [JSON Schema v1](docs/events/user-registered.v1.schema.json) |

Patrón outbox (como `services/rentals`): el usuario y el evento se guardan en la misma transacción y `OutboxPublisher`
los envía con confirmación del broker, reintentando con espera exponencial (máx. 60 s) si RabbitMQ no está disponible.
Entrega al menos una vez: los consumidores deben deduplicar por `eventId` (también va como `messageId` AMQP).
El evento no incluye el email (dato personal); los consumidores identifican al usuario por `userId`.

### Pruebas
`./mvnw verify` (H2). Contra PostgreSQL real: definir `TEST_DB_URL`, `TEST_DB_USER` y `TEST_DB_PASSWORD`
(las pruebas escriben en la base de datos: usar una dedicada). La prueba con RabbitMQ real se activa con
`RUN_RABBIT_TESTS=true` y las variables `RABBITMQ_*`. Peticiones manuales en `http/identity.http`.

La cobertura queda en `target/site/jacoco/index.html` ([resultados](../../../docs/pruebas-y-demostracion.md#cobertura-de-las-pruebas)).

## Relación con la arquitectura objetivo

El [registro ADR](../../../docs/adr/README.md) conserva los estados y fuentes canónicas de las decisiones. ADR-06 está aceptado para infraestructura Docker/AWS; Terraform y su verificación siguen pendientes y los otros ADR propuestos no cambian de estado. La guía describe la implementación actual. La federación OIDC, coordinación distribuida, adopción completa de puertos y adaptadores y portabilidad requieren iteraciones y pruebas. ADR-20 y ADR-21 documentan decisiones específicas de Viajes.

## Dominio adoptado

Esta carpeta se integra en **Usuarios** conforme al ADR-01. Los nombres, puertos y comandos anteriores describen la implementación existente. La [tabla de propiedad](../../../docs/propiedad-datos.md) guía la migración de responsabilidades y datos al catálogo de 13 dominios.

## Perfiles integrados desde develop

Usuarios sirve /profiles y /profiles/me en el mismo puerto 8100. La API y el consumidor UserRegistered incorporados desde remoto conservan autenticaci?n JWT, baja l?gica, idempotencia y DLQ. La migraci?n V5 ampl?a la tabla de perfiles existente y a?ade processed_events. La gu?a detallada est? en [Perfiles](docs/profiles-api.md).
