# Reservas

Crea, confirma, cancela y caduca reservas según el [ADR-14](../../../docs/adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md). Módulo Maven Java 17 del reactor, puerto 8106 y base privada `urbanmove_reservations`.

## Estado actual

Están el contrato, las reglas del dominio y la base de datos. Faltan los casos de uso, la llamada a Flota y los eventos: la API responde 501. El trabajo se sigue en la [#1](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/1).

| Contrato | Fuente |
| --- | --- |
| API HTTP 1.0.0 | [openapi.yaml](src/main/resources/static/openapi.yaml) |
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

Se publicarán en `urbanmove.events` con el sobre CloudEvents que exige el [ADR-13](../../../docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md).

| Evento | Cuándo |
| --- | --- |
| `VehicleReserved` | Flota ha asignado el vehículo a la reserva |
| `ReservationCancelled` | El usuario cancela una reserva que tenía vehículo |
| `ReservationExpired` | Vence una reserva que tenía vehículo |

Diferencias con la propuesta 1.0.0, que no llegó a publicarse:

- `reservationId` es el UUID público, no el identificador numérico interno.
- `userId` es obligatorio en los tres, porque Historial lo necesita.
- `resourceType` pasa a `vehicleType` y `BIKE` a `BICYCLE`, como en Flota. Es opcional porque Flota no devuelve el tipo al asignar.
- `expiredAt` pasa a `time`, el instante del hecho.
- Desaparece `cancellationReason`: el evento solo cubre la cancelación del usuario.

## Caducidad

La función [`reservation_expiry`](../../lambdas/reservation_expiry/README.md) llama a `POST /api/v1/internal/reservations/expire-timed-out` con `X-Internal-Token`. Espera una respuesta JSON en menos de 10 segundos, por lo que el contrato no usa 204 y la liberación en Flota se hace después de responder.

## Código y datos

Arquitectura hexagonal ([ADR-16](../../../docs/adr/ADR-16-arquitectura-hexagonal.md)), comprobada con ArchUnit:

- `domain`: `Reservation` y `VehicleAssignment`, con sus transiciones. Reciben el instante como dato, sin leer el reloj.
- `application`: los puertos de los repositorios.
- `infrastructure`: adaptadores web y de PostgreSQL.

| Migración | Contenido |
| --- | --- |
| V1 | Esquema inicial. Su tabla `vehicles` ya no se usa, porque la autoridad es Flota, y se retirará al final |
| V2 | UUID público, versión, clave de idempotencia, los seis estados, índices de reserva activa y `fleet_assignments` |
| V3 | `reservations_outbox`, todavía sin uso |

- **Exclusión:** dos índices únicos parciales impiden una segunda reserva activa del mismo vehículo o usuario, también con varias réplicas.
- **Carreras:** cada cambio se guarda solo si la versión sigue siendo la que se leyó. Si no, hay que volver a leer y decidir.
- **Asignación aparte:** la liberación en Flota puede terminar después que la reserva, por eso tiene su propia fila y estado.
- **Liberación repetible:** Flota v3 exige el mismo `If-Match` y la misma `Idempotency-Key` en cada reintento, y ambos se guardan antes de llamar. Si se perdió la respuesta al asignar, la clave se guarda primero y el `ETag`, en cuanto se consulta.

### Si una migración se detiene

**`V2 detenida: la tabla reservations tiene filas`.** El servicio nunca ha creado reservas, así que se insertaron a mano. Hacer una copia, revisarlas y vaciar la tabla antes de volver a arrancar.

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

Las de base de datos necesitan un PostgreSQL desechable, porque borran sus tablas. Sin `RESERVATIONS_TEST_DB_URL`, `RESERVATIONS_TEST_DB_USER` y `RESERVATIONS_TEST_DB_PASSWORD` se omiten. El [CI](../../../.github/workflows/reservations.yml) las ejecuta siempre.

## F11 integration

[Fleet v3](../fleet/docs/f11/README.md) is implemented locally. Reservations must persist STARTING before preparing the handoff with fleet.handoff and exclude cancellation and expiry. This coordination remains pending.
