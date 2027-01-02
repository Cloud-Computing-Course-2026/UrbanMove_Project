# Historial

Servicio de solo lectura que construye el historial de actividad a partir de eventos, según el [ADR-22](../../../docs/adr/ADR-22-historial-como-microservicio-independiente.md). Módulo Maven Java 17 del reactor, puerto 8111 y base privada `urbanmove_history`.

## Estado actual

| Parte | Estado |
| --- | --- |
| Historial de usuario | Altas, reservas y viajes. Viajes sigue en demo, con vehículos y zonas inventados |
| Historial de vehículo | Pendiente, segundo incremento. La auditoría de cambios de cada vehículo pertenece a Flota |

## API

`GET /history/me?page=0&size=20` devuelve las entradas del usuario del token, de la más reciente a la más antigua según el instante del hecho. El usuario sale del `sub` del JWT de Identidad, verificado en local según el [contrato del token](../users/docs/contrato-token.md). Contrato en [openapi.yaml](src/main/resources/static/openapi.yaml), servido también en `/openapi.yaml`.

| Respuesta | Cuándo |
| --- | --- |
| 200 | Página del historial, vacía si no hay actividad |
| 400 | `page` negativa o no numérica, o `size` fuera de 1 a 100 |
| 401 | Falta el token, está manipulado, ha caducado, es de otro emisor, no incluye `history` en `aud` o es de un servicio |

La versión 1.1.0 añade las actividades de reservas y la 1.2.0 las de viajes. Son compatibles con la 1.0.

Cada viaje tiene dos entradas, una al empezar y otra al terminar, con el mismo `referenceId`. El campo `ride` lleva sus datos y es `null` en las demás actividades:

| Dato de `ride` | Inicio | Fin |
| --- | --- | --- |
| Vehículo, tipo y zona de origen | Sí | Sí |
| Zona de destino, duración en segundos, `preliminaryCost` y moneda | `null` | Sí |
| `reservationId` | Si vino de una reserva | Si vino de una reserva |

- **El coste es preliminar.** Lo calcula Viajes y aquí solo se muestra: no es un cobro.
- El vehículo y las zonas son identificadores, porque el evento no trae nombres.
- `reservationId` es el `referenceId` de las actividades de esa reserva. No se comprueba contra Reservas.

## Eventos

| Evento | Actividad | Referencia | Fecha |
| --- | --- | --- | --- |
| `UserRegistered` | `ACCOUNT_CREATED` | Ninguna | `registeredAt` |
| `VehicleReserved` | `VEHICLE_RESERVED` | UUID público de la reserva | `time` del evento |
| `ReservationCancelled` | `RESERVATION_CANCELLED` | UUID público de la reserva | `time` del evento |
| `ReservationExpired` | `RESERVATION_EXPIRED` | UUID público de la reserva | `time` del evento |
| `RideStarted` | `RIDE_STARTED` | UUID del viaje | `startedAt` |
| `RideFinished` | `RIDE_FINISHED` | UUID del viaje | `finishedAt` |

~~~text
urbanmove.events --UserRegistered--> urbanmove.history.user-registered
    --(rechazado)--> urbanmove.history.dlx --> urbanmove.history.user-registered.dlq

urbanmove.events --urbanmove.reservations.<Evento>.v1--> urbanmove.history.reservations
    --(rechazado)--> urbanmove.history.dlx --> urbanmove.history.reservations.dlq

urbanmove.events --RideStarted, RideFinished--> urbanmove.history.rides
    --(rechazado)--> urbanmove.history.dlx --> urbanmove.history.rides.dlq
~~~

- Cada productor tiene su cola: un problema con los mensajes de uno no retrasa los del otro. Las de Reservas y Viajes se enlazan a los tipos exactos, sin comodines.
- El evento y la entrada se guardan en la misma transacción. `processed_events` evita duplicados en una reentrega.
- Un fallo pasajero se reintenta 3 veces (1, 2 y 4 s) y después va a la DLQ. Un mensaje inválido va directo a la DLQ.
- Se consumen los sobres actuales de [Identidad](../users/docs/events/user-registered.v1.schema.json) y de [Viajes](../rentals/docs/events.schema.json), y los [CloudEvents de Reservas](../reservations/src/main/resources/static/asyncapi.yaml). Solo se validan los campos que se usan, así que uno nuevo no rompe el consumidor.
- De Reservas se admite el esquema 1.x y de Viajes `schemaVersion` 1. Otra versión mayor o un tipo desconocido van a la DLQ.
- Un evento desordenado queda en su sitio, porque la consulta ordena por la fecha del hecho. Si el fin de un viaje llega antes que su inicio, se muestra ya: trae todos los datos.
- El historial empieza con los eventos recibidos desde que existe la cola. Los hechos anteriores no aparecen.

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

Usa H2 y omite las pruebas de RabbitMQ. Para ejecutarlas todas con servicios reales, definir `TEST_DB_URL`, `TEST_DB_USER`, `TEST_DB_PASSWORD`, `RUN_RABBIT_TESTS=true` y las variables `RABBITMQ_*`. [History CI](../../../.github/workflows/history.yml) lo hace en cada cambio y además prueba en Compose el recorrido de registro a historial el de los eventos de Reservas y el de un viaje real. Las pruebas leen los contratos de Reservas y de Viajes, no una copia: si cambian de forma incompatible, fallan. La cobertura queda en `target/site/jacoco/index.html` ([resultados](../../../docs/pruebas-y-demostracion.md#cobertura-de-las-pruebas)).

### Recorrido con servicios reales

`e2e/reservas.py` publica en RabbitMQ los ejemplos del contrato y comprueba `GET /history/me`: repetidos, desordenados, uno inválido, otro usuario y PostgreSQL parado un momento. Necesita PyYAML.

`e2e/viajes.py` inicia y termina viajes en el servicio de Viajes y los busca en el historial: con reserva y sin ella, reenviados, con Historial parado y uno inválido. Usa usuarios nuevos de Identidad. Viajes sigue en demo y acepta cualquier usuario, así que no prueba su integración con Flota ni con Reservas. Cambia la reserva de la demo en la base de Viajes, por lo que solo debe usarse en un entorno desechable.

`e2e/compose.temporal.yaml` usa otros volúmenes y no toca los de desarrollo, pero sí los mismos puertos: hay que parar antes ese entorno. Con un `.env` completo, desde la raíz, en Bash:

~~~sh
C="--env-file .env -f docker-compose.yml -f applications/services/history/e2e/compose.temporal.yaml --profile domains --profile rentals-demo"
for s in postgres identity-service history-service rentals-service; do docker compose $C build $s; done
docker compose $C up -d --wait postgres rabbitmq
docker compose $C up -d --no-deps identity-service history-service rentals-service
python applications/services/history/e2e/reservas.py $C
python applications/services/history/e2e/viajes.py $C
docker compose $C down -v
~~~

`down -v` borra solo los volúmenes temporales, siempre que se use con las mismas opciones.
