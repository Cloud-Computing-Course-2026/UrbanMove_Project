# Historial

Servicio de solo lectura que construye el historial de actividad a partir de eventos, según el [ADR-22](../../../docs/adr/ADR-22-historial-como-microservicio-independiente.md). Módulo Maven Java 17 del reactor, puerto 8111 y base privada `urbanmove_history`.

## Estado actual

| Parte | Estado |
| --- | --- |
| Historial de usuario | Entrada `ACCOUNT_CREATED` a partir de `UserRegistered`. Reservas y viajes pendientes de que #1 y #2 publiquen sus eventos |
| Historial de vehículo | Pendiente, segundo incremento. La auditoría de cambios de cada vehículo pertenece a Flota |

## API

`GET /history/me?page=0&size=20` devuelve las entradas del usuario del token, de la más reciente a la más antigua según el instante del hecho. El usuario sale del `sub` del JWT de Identidad, verificado en local según el [contrato del token](../users/docs/contrato-token.md). Contrato en [openapi.yaml](src/main/resources/static/openapi.yaml), servido también en `/openapi.yaml`.

| Respuesta | Cuándo |
| --- | --- |
| 200 | Página del historial, vacía si no hay actividad |
| 400 | `page` negativa o no numérica, o `size` fuera de 1 a 100 |
| 401 | Falta el token, está manipulado, ha caducado, es de otro emisor, no incluye `history` en `aud` o es de un servicio |

## Eventos

~~~text
urbanmove.events --UserRegistered--> urbanmove.history.user-registered
    --(rechazado)--> urbanmove.history.dlx --> urbanmove.history.user-registered.dlq
~~~

- El evento y la entrada se guardan en la misma transacción. `processed_events` evita duplicados en una reentrega.
- Un fallo pasajero se reintenta 3 veces (1, 2 y 4 s) y después va a la DLQ. Un mensaje inválido va directo a la DLQ.
- Se consume el [sobre actual de Identidad](../users/docs/events/user-registered.v1.schema.json) y solo se validan los campos que se usan.
- El historial empieza con los eventos recibidos desde que existe la cola. Las cuentas anteriores no aparecen.

## Estructura

`domain` no depende de nada, `application` contiene los casos de uso y sus puertos, e `infrastructure` los adaptadores HTTP, RabbitMQ y JDBC. `HistoryApplication` conecta las piezas. `HistoryArchitectureTest` comprueba los límites del [ADR-16](../../../docs/adr/ADR-16-arquitectura-hexagonal.md) sin excepciones.

## Configuración

| Variable | Uso |
| --- | --- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Base `urbanmove_history`. En Compose la contraseña es `HISTORY_DB_PASSWORD` |
| `JWT_SECRET` | El mismo que Identidad, mínimo 32 bytes. Sin él el servicio no arranca |
| `JWT_ISSUER` | Emisor que se acepta, el mismo que Identidad. Sin él el servicio no arranca. `urbanmove-local` en Compose |
| `HISTORY_EVENTS_ENABLED` | Consumo de eventos. `false` por defecto, `true` en Compose |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | Conexión con RabbitMQ |
| `PORT`, `MANAGEMENT_PORT` | API (8111) y Actuator interno (8181) |

## Arranque y pruebas

Con `HISTORY_DB_PASSWORD` en el `.env`, desde la raíz:

~~~sh
docker compose --profile domains up --build -d history-service identity-service
~~~

Si el volumen de PostgreSQL ya existía, crear antes la base con la [guía de migración](../../../docs/migracion-dominios.md#añadir-historial-a-un-volumen-existente).

Para compilar y probar el servicio:

~~~sh
cd applications
./mvnw -B -ntp -pl services/history verify
~~~

Usa H2 y omite las pruebas de RabbitMQ. Para ejecutarlas todas con servicios reales, definir `TEST_DB_URL`, `TEST_DB_USER`, `TEST_DB_PASSWORD`, `RUN_RABBIT_TESTS=true` y las variables `RABBITMQ_*`. [History CI](../../../.github/workflows/history.yml) lo hace en cada cambio y además prueba en Compose el recorrido de registro a historial. La cobertura queda en `target/site/jacoco/index.html` ([resultados](../../../docs/pruebas-y-demostracion.md#cobertura-de-las-pruebas)).
