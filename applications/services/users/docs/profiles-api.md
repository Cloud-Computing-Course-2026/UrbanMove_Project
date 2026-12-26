# API de Perfiles integrada en Usuarios

- **Puerto de desarrollo**: 8100
- **Base de datos**: `urbanmove_users` (PostgreSQL, propiedad del dominio Usuarios; migraci?n Flyway V5)
- **Responsabilidad**: Gestión de datos de contacto del usuario (nombre, correo, teléfono, preferencias de transporte, bajas lógicas).
- **Restricción explícita**: No emite tokens ni valida sesiones; consume el identificador de usuario validado previamente por `identity`.

## API
Todas las rutas exigen `Authorization: Bearer <accessToken de Identidad>`. Orden de comprobación: token (401),
permiso (403) y después el cuerpo (400), para no dar detalles de validación a quien no tiene permiso.

| Método y ruta | Quién | Respuestas |
| --- | --- | --- |
| `POST /profiles` | el propio usuario | 201 creado · 200 si ya existía: rellena solo los campos vacíos (idempotente) · 400 · 401 |
| `GET /profiles/me` | el propio usuario | 200 · 401 · 404 "Perfil aún no creado: créalo con POST /profiles" |
| `GET /profiles/{userId}` | propietario o ADMIN | 200 · 400 · 401 · 403 · 404 |
| `PUT /profiles/{userId}` | propietario o ADMIN | 200 · 400 · 401 · 403 · 404 · 409 dado de baja |
| `DELETE /profiles/{userId}` | propietario o ADMIN | 204 baja lógica, idempotente · 400 · 401 · 403 · 404 |

Contrato completo en `../src/main/resources/static/openapi.yaml` (servido en `/openapi.yaml`) y peticiones de
ejemplo en `../http/profiles.http`. Errores en `application/problem+json` con `correlationId`.

## Datos (almacenamiento propio de Usuarios `urbanmove_users`, Flyway)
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
  repetido no hace nada. Hace falta porque la entrega es "al menos una vez": un mensaje puede llegar más de una vez
  (AWS Academy Cloud Architecting, módulo 13, sobre las colas estándar de SQS; con RabbitMQ pasa lo mismo si se pierde el ack). Si el usuario ya creó su perfil con `POST`, se respeta.
- **Consistencia eventual:** justo después del registro el perfil puede no existir todavía. La app llama a
  `POST /profiles` (idempotente) tras el primer login, sin depender de que el evento haya llegado: si
  el evento ya creó el perfil vacío, el `POST` rellena los campos vacíos (también el email, del token) sin pisar los que tengan valor.
- **Mensaje inválido** (JSON roto, otro tipo, otra `schemaVersion`, `userId` no UUID): directo a la DLQ.
- **Error transitorio** (p. ej. BD caída): 3 reintentos con espera 1 s, 2 s y 4 s; después, a la DLQ, para que un mensaje que
  siempre falla no atasque la cola (AWS Academy Cloud Developing, módulo 10: DLQ con `maxReceiveCount` bajo).
  Lo comprueban `ListenerRetryTest` (sin broker) y `RabbitConsumerTest` (con RabbitMQ real).
- El ack a RabbitMQ se envía tras el commit; el `correlationId` del sobre va a los logs.

### RabbitMQ y su equivalente en AWS
RabbitMQ es un agente de mensajes (*message broker*). En AWS el servicio gestionado de ese tipo es **Amazon MQ** (AWS
Academy Cloud Architecting, módulo 13). Admite ActiveMQ y RabbitMQ ([documentación de AWS](https://docs.aws.amazon.com/amazon-mq/latest/developer-guide/welcome.html)).
Se cambiaría la configuración de conexión (`RABBITMQ_*` y SSL), no la lógica.

El patrón es el fan-out visto en clase (publicación/suscripción: AWS Academy Cloud Developing, módulo 10), que
también se puede montar con SNS y SQS:

| SNS/SQS (AWS) | Aquí (RabbitMQ) | Dónde se ve |
| --- | --- | --- |
| Tópico SNS | Exchange topic `urbanmove.events` | Cloud Developing, módulo 10 |
| Política de filtro de la suscripción | Binding con la routing key `UserRegistered` | Cloud Developing, módulo 10 |
| Una cola SQS por consumidor, suscrita al tópico | Cola `urbanmove.profiles.user-registered` | Cloud Architecting, módulo 13 |
| DLQ con `maxReceiveCount` | `urbanmove.profiles.dlx` → `urbanmove.profiles.user-registered.dlq` (tras 3 reintentos) | Cloud Developing, módulo 10 |
| Borrar el mensaje antes de que acabe el tiempo de visibilidad | Ack tras el commit | Cloud Developing, módulo 10 |

Una diferencia: en SQS el consumidor sondea la cola (Cloud Architecting, módulo 13); RabbitMQ le entrega los mensajes.

Para una aplicación nueva hecha solo para AWS, lo habitual sería SNS/SQS: el caso típico de Amazon MQ es aprovechar una
aplicación que ya usa un broker (Cloud Architecting, módulo 13). Aquí se mantiene RabbitMQ porque es el bus acordado por el equipo,
funciona igual en local y en CI, e Identidad y Viajes ya publican en él.

## Seguridad
Verificación local del JWT en cada servicio, también si en AWS se pone API Gateway delante; TLS en el balanceador,
`JWT_SECRET` con KMS y roles de IAM en AWS.
Razonamiento y citas del temario en la [nota técnica de seguridad de Perfiles](seguridad-perfiles.md), que remite al registro ADR común y no constituye una decisión ADR adicional.

## Observabilidad
- `X-Correlation-ID` en respuestas, errores y logs JSON (también al consumir eventos).
- `/actuator/health` (`/liveness`, `/readiness`) y `/actuator/prometheus` con
  `profiles_events_consumed_total{result=processed|duplicate|rejected|failed}`.
- En el Compose integrado de Usuarios, Actuator escucha en `MANAGEMENT_PORT=8180`, que no se publica.

## Variables de entorno
| Variable | Por defecto | Uso |
| --- | --- | --- |
| `PORT` | 8100 | Puerto de la API |
| `MANAGEMENT_PORT` | igual que `PORT` | Puerto de Actuator (8180 en el Compose integrado) |
| `JWT_SECRET` | — (obligatoria) | La misma clave que Identidad; sin ella no arranca (`StartupWithoutSecretTest`) |
| `JWT_ISSUER` | — (obligatoria; `urbanmove-local` en Compose) | Emisor que se acepta, el mismo que en Identidad |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | H2 en `./data` | PostgreSQL `urbanmove_users` |
| `PROFILES_EVENTS_ENABLED` | `false` (`true` en compose) | Consumir `UserRegistered` |
| `RABBITMQ_HOST/PORT/USER/PASSWORD` | localhost/5672/—/— | Broker |

## Ejecutar y probar
```bash
./mvnw verify                      # Checkstyle + tests (H2)
docker compose up -d profiles-service   # desde la raíz, con JWT_SECRET y las contraseñas en .env (ver .env.example)
```
Tests contra PostgreSQL real: `TEST_DB_URL`, `TEST_DB_USER`, `TEST_DB_PASSWORD`. Con RabbitMQ real:
`RUN_RABBIT_TESTS=true` y `RABBITMQ_*`. El CI (`.github/workflows/profiles.yml`) hace ambas cosas, construye la
imagen etiquetada con el SHA del commit y publica el jar y los informes de tests.
