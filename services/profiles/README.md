# [US-02] Microservicio de Perfiles de Usuario (`profiles`)

- **Puerto de desarrollo**: 8101
- **Base de datos**: `urbanmove_profiles` (PostgreSQL, creada por `infra/init.sql`; `docs/propiedad-datos.md` la llama `profiles_db`)
- **Responsabilidad**: Gestión de datos de contacto del usuario (nombre, correo, teléfono, preferencias de transporte, bajas lógicas).
- **Restricción explícita**: No emite tokens ni valida sesiones; consume el identificador de usuario validado previamente por `identity`.

## API
Todas las rutas exigen `Authorization: Bearer <accessToken de Identidad>`. Orden de comprobación: token (401),
permiso (403) y después el cuerpo (400), para no dar detalles de validación a quien no tiene permiso.

| Método y ruta | Quién | Respuestas |
| --- | --- | --- |
| `POST /profiles` | el propio usuario | 201 creado · 200 si ya existía (idempotente) · 400 · 401 |
| `GET /profiles/me` | el propio usuario | 200 · 401 · 404 "Perfil aún no creado: créalo con POST /profiles" |
| `GET /profiles/{userId}` | propietario o ADMIN | 200 · 400 · 401 · 403 · 404 |
| `PUT /profiles/{userId}` | propietario o ADMIN | 200 · 400 · 401 · 403 · 404 · 409 dado de baja |
| `DELETE /profiles/{userId}` | propietario o ADMIN | 204 baja lógica, idempotente · 400 · 401 · 403 · 404 |

Contrato completo en `src/main/resources/static/openapi.yaml` (servido en `/openapi.yaml`) y peticiones de
ejemplo en `http/profiles.http`. Errores en `application/problem+json` con `correlationId`.

## Datos (BD propia `urbanmove_profiles`, Flyway)
- `user_profiles`: `user_id` (= `sub` del JWT, clave foránea lógica), datos de contacto, preferencias, `status`
  `ACTIVE|DEACTIVATED` y fechas. La baja es lógica: la fila nunca se borra. `preferred_vehicle_type` va sin CHECK
  hasta que el grupo decida `BIKE` o `BICYCLE`. `docs/propiedad-datos.md` cita también `contact_methods`: con el
  alcance de la issue basta una tabla.
- `processed_events`: `eventId` de cada evento ya aplicado (idempotencia del consumidor).

## Eventos
Consume `UserRegistered` (sobre camelCase de identity; sin email). No publica eventos: el catálogo
(`docs/eventos.md`) no define ninguno de Perfiles, así que no necesita outbox.

```
urbanmove.events (topic) --UserRegistered--> urbanmove.profiles.user-registered
    --rechazado--> urbanmove.profiles.dlx --> urbanmove.profiles.user-registered.dlq
```
- **Idempotencia:** en una transacción se registra el `eventId` y se crea el perfil vacío si no existe. Un evento
  repetido no hace nada. Si el usuario ya creó su perfil con `POST`, se respeta.
- **Consistencia eventual:** justo después del registro el perfil puede no existir todavía. La app llama a
  `POST /profiles` (idempotente) tras el primer login, sin depender de que el evento haya llegado.
- **Mensaje inválido** (JSON roto, otro tipo, otra `schemaVersion`, `userId` no UUID): directo a la DLQ.
- **Error transitorio** (p. ej. BD caída): 3 reintentos con espera 1 s, 2 s y 4 s; después, a la DLQ.
  Lo comprueban `ListenerRetryTest` (sin broker) y `RabbitConsumerTest` (con RabbitMQ real).
- El ack a RabbitMQ se envía tras el commit; el `correlationId` del sobre va a los logs.

### Equivalencia con SNS/SQS
Es el mismo fan-out visto en clase (un tópico reparte a una cola por consumidor, con DLQ), con RabbitMQ en vez de SNS y SQS:

| En clase (AWS) | Aquí (RabbitMQ) |
| --- | --- |
| Tópico SNS | Exchange topic `urbanmove.events` |
| Suscripción de una cola al tópico, con filtro | Binding con la routing key `UserRegistered` |
| Una cola SQS por consumidor | Cola `urbanmove.profiles.user-registered` |
| DLQ de la cola (tras N recepciones) | `urbanmove.profiles.dlx` → `urbanmove.profiles.user-registered.dlq` (tras 3 reintentos) |
| Borrar el mensaje de SQS al terminar | Ack tras el commit |

Se mantiene RabbitMQ porque es el bus acordado por el equipo, funciona igual en local y en CI, e Identidad y Viajes ya
publican en él. La idempotencia por `eventId` haría falta igual: SQS estándar también puede entregar un mensaje más de una vez.

## Seguridad
Verificación local del JWT en cada servicio, también si en AWS se pone API Gateway delante; TLS en el balanceador,
`JWT_SECRET` con KMS y roles de IAM en AWS.
Razonamiento y citas del temario en `docs/adr-borrador-seguridad-jwt.md`.

## Observabilidad
- `X-Correlation-ID` en respuestas, errores y logs JSON (también al consumir eventos).
- `/actuator/health` (`/liveness`, `/readiness`) y `/actuator/prometheus` con
  `profiles_events_consumed_total{result=processed|duplicate|rejected|failed}`.
- En Docker, Actuator escucha en `MANAGEMENT_PORT=8181`, que no se publica.

## Variables de entorno
| Variable | Por defecto | Uso |
| --- | --- | --- |
| `PORT` | 8101 | Puerto de la API |
| `MANAGEMENT_PORT` | igual que `PORT` | Puerto de Actuator (8181 en Docker) |
| `JWT_SECRET` | — (obligatoria) | La misma clave que Identidad; sin ella no arranca (`StartupWithoutSecretTest`) |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | H2 en `./data` | PostgreSQL `urbanmove_profiles` |
| `PROFILES_EVENTS_ENABLED` | `false` (`true` en compose) | Consumir `UserRegistered` |
| `RABBITMQ_HOST/PORT/USER/PASSWORD` | localhost/5672/guest/guest | Broker |

## Ejecutar y probar
```bash
./mvnw verify                      # Checkstyle + tests (H2)
docker compose up -d profiles-service   # desde la raíz, con JWT_SECRET en .env
```
Tests contra PostgreSQL real: `TEST_DB_URL`, `TEST_DB_USER`, `TEST_DB_PASSWORD`. Con RabbitMQ real:
`RUN_RABBIT_TESTS=true` y `RABBITMQ_*`. El CI (`.github/workflows/profiles.yml`) hace ambas cosas, construye la
imagen etiquetada con el SHA del commit y publica el jar y los informes de tests.
