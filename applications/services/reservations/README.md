# Reservas

Crea, confirma, cancela y caduca reservas según el [ADR-14](../../../docs/adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md). Módulo Maven Java 17 del reactor, puerto 8106 y base privada `urbanmove_reservations`.

## Estado actual

La API permite crear, consultar, confirmar y cancelar reservas con Identidad y Flota. La función `reservation_expiry` puede caducar las vencidas, pero todavía nadie la programa. Los eventos se publican en RabbitMQ y los consumen Historial y el lago. El trabajo se sigue en la [#1](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/1).

| Contrato | Fuente |
| --- | --- |
| API HTTP 1.1.0 | [openapi.yaml](src/main/resources/static/openapi.yaml) |
| Eventos 2.0.0 | [asyncapi.yaml](src/main/resources/static/asyncapi.yaml) y [JSON Schema](src/main/resources/static/reservation.v1.schema.json) |

`ReservationsContractTest` valida las referencias, los ejemplos y una lista de [eventos inválidos](src/test/resources/contracts/invalid-events.json).

## Reglas

- **Crear** guarda la reserva `PENDING` y pide el vehículo a Flota, la única que decide si está disponible. Si Flota no da una respuesta concluyente, la API devuelve 202 y el servicio lo reintenta durante 60 s. Después cancela la reserva.
- **Confirmar** es una acción del usuario: el enunciado pide crear, confirmar o cancelar (apartado 3.1) y caducar la reserva que no se confirma a tiempo (apartado 5). Es uno de los «requisitos aplicables» que exige el ADR-14 para pasar a `CONFIRMED`. No amplía el plazo.
- **Caducar** ocurre al llegar a `expiresAt`, también si está confirmada. En ese instante exacto gana la caducidad. El plazo previsto es de 15 minutos.
- **Cancelar** guarda el cambio e intenta liberar el vehículo en Flota una vez. Si falla, se libera después sin afectar a la cancelación.
- **Una reserva activa** por usuario y por vehículo, contando `PENDING`, `CONFIRMED` y `STARTING`.
- **Repetir** la creación con la misma `Idempotency-Key` y el mismo vehículo devuelve la reserva original en su estado actual. Con otro vehículo, 409.
- **Privacidad:** el usuario sale del `sub` del [token](../users/docs/contrato-token.md). La reserva de otra persona responde 404, igual que una inexistente.

`STARTING` y `CONSUMED` figuran en el contrato, pero no se usarán hasta integrar Viajes.

## Eventos

Se publican en `urbanmove.events` con el sobre CloudEvents que exige el [ADR-13](../../../docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md).

| Evento | Cuándo |
| --- | --- |
| `VehicleReserved` | Flota ha asignado el vehículo a la reserva |
| `ReservationCancelled` | El usuario cancela una reserva que tenía vehículo |
| `ReservationExpired` | Vence una reserva que tenía vehículo |

### Publicación

El evento se guarda en `reservations_outbox` en la misma transacción que el cambio (patrón *outbox*). Cada segundo, el publicador envía los pendientes y espera la confirmación de RabbitMQ.

- **`sent_at`** solo se rellena si RabbitMQ confirma el mensaje y no lo devuelve por falta de cola.
- **Si falla**, se reintenta a los 1, 2, 4... segundos, con un máximo de 60. El evento nunca se descarta.
- **Varias réplicas:** cada una reclama un evento distinto con `FOR UPDATE SKIP LOCKED` y le pone un `lease` propio durante 30 s. Esa transacción termina antes de llamar a RabbitMQ.
- **Si una réplica cae**, otra retoma el evento al acabar los 30 s. Si ya se había enviado, llega dos veces con el mismo `id` y el consumidor descarta la copia.
- **Sin RabbitMQ** el servicio arranca, acepta reservas y sigue listo (*readiness*). Un hilo propio evita que retrase la liberación de vehículos.

Que RabbitMQ confirme solo garantiza que lo recibió al menos una cola. Un consumidor que nunca haya arrancado no tiene cola y no recibe lo anterior: hay que arrancar Historial y el lago antes de activar la publicación en un entorno nuevo.

El lago guarda los tres eventos en `raw/`, pero sus marts todavía no los cuentan: esperan el tipo sin el prefijo `urbanmove.reservations.`.

Diferencias con la propuesta 1.0.0, que no llegó a publicarse:

- `reservationId` es el UUID público, no el identificador numérico interno.
- `userId` es obligatorio en los tres, porque Historial lo necesita.
- `resourceType` pasa a `vehicleType` y `BIKE` a `BICYCLE`, como en Flota. Es opcional porque Flota no devuelve el tipo al asignar.
- `expiredAt` pasa a `time`, el instante del hecho.
- Desaparece `cancellationReason`: el evento solo cubre la cancelación del usuario.

## Caducidad

La función [`reservation_expiry`](../../lambdas/reservation_expiry/README.md) llama a `POST /api/v1/internal/reservations/expire-timed-out` con `X-Internal-Token`. La función espera una respuesta JSON en menos de 10 segundos.

- **Respuesta:** 200 con `expired` y `hasMore`, también si no había ninguna vencida. Sin el token correcto, 401.
- **Lote:** como máximo 100 por llamada, de la más antigua a la más reciente. A los 3 segundos no empieza ninguna más. `hasMore` indica que quedan vencidas.
- **Una transacción por reserva:** si una falla, se anota en el registro y se sigue con las demás. La que falló queda pendiente y `hasMore` es `true`.
- **Ejecuciones simultáneas:** cada reserva se bloquea con `FOR UPDATE SKIP LOCKED`, así que otra ejecución la salta en lugar de esperar. Repetir la llamada no cambia nada.
- **Flota:** no se la llama desde aquí. La liberación queda anotada y la hace el reconciliador.
- **Token:** se compara en tiempo constante, para que lo que tarda la respuesta no dé pistas sobre él.

Si la función no se ejecuta, una reserva vencida tampoco se puede confirmar ni cancelar, y no impide crear otra. Lo que se retrasa es guardar su caducidad, liberar el vehículo en Flota y el evento.

## Código y datos

Arquitectura hexagonal ([ADR-16](../../../docs/adr/ADR-16-arquitectura-hexagonal.md)), comprobada con ArchUnit:

- `domain`: `Reservation` y `VehicleAssignment`, con sus transiciones. Reciben el instante como dato, sin leer el reloj.
- `application`: crear, confirmar, cancelar, caducar y reconciliar, y los puertos que necesitan.
- `infrastructure`: adaptadores web, de PostgreSQL, de la outbox, de RabbitMQ y de Flota. Las rutas, cabeceras y códigos de Flota solo están en `FleetV3Assignments`.

| Migración | Contenido |
| --- | --- |
| V1 | Esquema inicial |
| V2 | UUID público, versión, clave de idempotencia, los seis estados, índices de reserva activa y `fleet_assignments` |
| V3 | `reservations_outbox`, donde los eventos se guardan con cada cambio |
| V4 | Borra `vehicles`, que no se usaba: la autoridad es Flota |

- **Exclusión:** dos índices únicos parciales impiden una segunda reserva activa del mismo vehículo o usuario, también con varias réplicas.
- **Carreras:** cada cambio se guarda solo si la versión sigue siendo la que se leyó. Si no, hay que volver a leer y decidir.
- **Asignación aparte:** la liberación en Flota puede terminar después que la reserva, por eso tiene su propia fila y estado.
- **Liberación repetible:** Flota v3 exige el mismo `If-Match` y la misma `Idempotency-Key` en cada reintento, y ambos se guardan antes de llamar. Si se perdió la respuesta al asignar, la clave se guarda primero y el `ETag`, en cuanto se consulta.

### Llamadas a Flota

La reserva y el UUID de operación se guardan antes de llamar, y la respuesta, en otra transacción. Durante la llamada no hay ninguna abierta. Límites: 1 s para conectar y 3 s para recibir la respuesta.

| Respuesta de Flota | Al asignar | Al liberar |
| --- | --- | --- |
| 200 o 201 | Vehículo asignado y evento `VehicleReserved` | Liberado |
| 404 | `CANCELLED`, el vehículo no existe | Se reintenta. Es definitivo cuando ya no puede llegar una petición de asignar |
| 409 | `CANCELLED`, el vehículo está ocupado | A revisión |
| Sin respuesta, 429 o 5xx | Se reintenta durante 60 s. Después, `CANCELLED` y se libera por si acaso | Se reintenta sin límite, con esperas de hasta 60 s |
| 401 | Otro token y un reintento. Si persiste, como sin respuesta | Igual |
| 400, 403, 412, 428 u otra | `CANCELLED` y a revisión | A revisión |

- **A revisión** significa fase `NEEDS_REVIEW` y un error en el registro. No se libera a ciegas.
- **Confirmación tardía:** si la reserva ya terminó, no se reabre. Se libera esa asignación.
- **Reconciliador:** cada segundo retoma lo pendiente. Con `FOR UPDATE SKIP LOCKED`, cada réplica toma filas distintas. Si un proceso cae, otro sigue a los 30 s.
- **Tras caducar**, el vehículo lo libera el reconciliador. Si alguien lo pide antes, crear caduca esa reserva e intenta liberarlo una vez antes de pedirlo. Si falla, responde 409.
- **Eventos:** cancelar o caducar solo genera evento si antes hubo `VehicleReserved`.

| Variable | Uso |
| --- | --- |
| `FLEET_URL`, `IDENTITY_URL` | Direcciones de Flota y de Identidad |
| `RESERVATIONS_CLIENT_ID`, `RESERVATIONS_CLIENT_SECRET` | Credenciales para pedir el token de servicio |
| `URBANMOVE_RESERVATION_TTL_MINUTES` | Plazo de la reserva, 15 por defecto |
| `JWT_SECRET`, `JWT_ISSUER` | Los mismos que Identidad, para verificar los tokens. Sin ellos el servicio no arranca |
| `URBANMOVE_INTERNAL_AUTH_TOKEN` | El que envía `reservation_expiry` en `X-Internal-Token`. Sin él el servicio no arranca |
| `RESERVATIONS_EVENTS_ENABLED` | Activa el publicador. En Compose, `true` por defecto; fuera, `false`. Desactivado, los eventos se guardan y esperan |
| `SPRING_RABBITMQ_HOST`, `_PORT`, `_USERNAME`, `_PASSWORD` | Conexión con RabbitMQ |
| `MANAGEMENT_PORT` | Puerto interno de Actuator, 8182 por defecto |

Sin las URL o el secreto el servicio arranca con un aviso, pero ninguna reserva obtiene vehículo.

### Observabilidad

- **Correlación:** `X-Correlation-ID` se conserva si es un UUID; si no, se genera. Va en la respuesta, en los registros y en los eventos.
- **Salud:** `/actuator/health/readiness` en el puerto 8182, que Compose no publica. Depende de la base, no de Flota, Identidad ni RabbitMQ.
- **Métricas** en `/actuator/prometheus`: `reservations_fleet_calls_total` por operación y resultado, `reservations_assignments` por fase, `reservations_events_total` por resultado (`published` o `failed`) y `reservations_outbox_pending`. Una asignación en `needs_review` necesita atención. También que los pendientes crezcan: RabbitMQ no responde o ninguna cola recibe los eventos.
- **Publicación:** `event_published` y `event_not_published`, con el evento, la correlación y el motivo del fallo.
- Los registros no incluyen tokens, secretos ni el usuario.

### Si una migración se detiene

**`V2 detenida: la tabla reservations tiene filas`.** El servicio nunca ha creado reservas, así que se insertaron a mano. Hacer una copia, revisarlas y vaciar la tabla antes de volver a arrancar.

**`V4 detenida: la tabla vehicles tiene filas que no son los ejemplos`.** Alguien insertó vehículos a mano. Hacer una copia, revisarlos y borrar esas filas antes de volver a arrancar.

**`must be owner of table reservations`.** El volumen es anterior a los roles por servicio y las tablas son del administrador. El [bootstrap](../../../docs/migracion-dominios.md) crea el rol, pero no cambia su dueño. Con una copia hecha, ejecutar una vez desde la raíz:

~~~sh
docker compose exec -T postgres psql -U urbanmove -d urbanmove_reservations \
  -c "ALTER TABLE IF EXISTS vehicles OWNER TO reservations" \
  -c "ALTER TABLE IF EXISTS reservations OWNER TO reservations" \
  -c "ALTER TABLE IF EXISTS flyway_schema_history OWNER TO reservations"
~~~

No borra datos. Después, `docker compose restart reservations-service`.

## Pruebas

~~~sh
cd applications
./mvnw -B -ntp -pl services/reservations verify
~~~

Las de base de datos necesitan un PostgreSQL desechable, porque borran sus tablas. Sin `RESERVATIONS_TEST_DB_URL`, `RESERVATIONS_TEST_DB_USER` y `RESERVATIONS_TEST_DB_PASSWORD` se omiten. Las de publicación necesitan además `RUN_RABBIT_TESTS=true` y las variables `RABBITMQ_*`. El [CI](../../../.github/workflows/reservations.yml) las ejecuta todas siempre.

En `verify`, Flota e Identidad se simulan con un servidor HTTP. Cada petición y cada respuesta se comparan con su OpenAPI, así que un cambio de contrato hace fallar estas pruebas. El reloj lo mueve cada prueba.

### Con los servicios reales

`e2e/recorrido.py` registra usuarios y vehículos y comprueba el recorrido completo, dos usuarios a la vez y Flota parada. El CI lo ejecuta en cada cambio. En local, con el `.env` ya creado, `e2e/compose.temporal.yaml` usa otros volúmenes y no toca los de desarrollo. Desde la raíz, en Bash:

~~~sh
C="--env-file .env -f docker-compose.yml -f applications/services/reservations/e2e/compose.temporal.yaml --profile domains"
docker compose $C up -d --build --wait postgres
docker compose $C up -d --build --no-deps identity-service fleet-service reservations-service
python applications/services/reservations/e2e/recorrido.py $C
~~~

`e2e/caducidad.py` ejecuta el `handler.py` de `reservation_expiry` sin modificarlo. Comprueba que solo caduca la reserva vencida y que otra persona puede reservar después el vehículo. Para no esperar 15 minutos, `compose.plazo-corto.yaml` baja el plazo a 15 segundos:

~~~sh
SHORT="${C/ --profile/ -f applications/services/reservations/e2e/compose.plazo-corto.yaml --profile}"
docker compose $SHORT up -d --no-deps --wait reservations-service
python applications/services/reservations/e2e/caducidad.py $SHORT
~~~

`e2e/eventos.py` crea, cancela y caduca reservas por la API y las busca en `GET /history/me` y en `raw/`. También para RabbitMQ y fuerza un reenvío, para comprobar que no se pierde ni se duplica nada. Sigue con el plazo corto y necesita Historial y el lago:

~~~sh
docker compose $SHORT up -d --build --wait rabbitmq localstack analytics-service
docker compose $SHORT up -d --build --no-deps history-service analytics-worker
python applications/services/reservations/e2e/eventos.py $SHORT
~~~

Al terminar:

~~~sh
docker compose $C down -v
~~~

Los contenedores y los puertos son los mismos que en desarrollo: hay que parar antes ese entorno. `down -v` borra solo los volúmenes temporales, siempre que se use con las mismas opciones.

Para probarlo a mano, [reservations.http](http/reservations.http) contiene las peticiones en orden.

## F11 integration

[Fleet v3](../fleet/docs/f11/README.md) is implemented locally. Reservations must persist STARTING before preparing the handoff with fleet.handoff and exclude cancellation and expiry. This coordination remains pending.
