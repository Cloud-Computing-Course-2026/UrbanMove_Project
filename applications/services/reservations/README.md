# Reservas

Crea, confirma, cancela y caduca reservas según el [ADR-14](../../../docs/adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md). Módulo Maven Java 17 del reactor, puerto 8106 y base privada `urbanmove_reservations`.

## Estado actual

El contrato está definido y la implementación, pendiente: todas las rutas responden 501. El trabajo se sigue en la [#1](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/1).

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

## Pruebas

~~~sh
cd applications
./mvnw -B -ntp -pl services/reservations verify
~~~

## F11 consumer contract proposal

The [Fleet handoff proposal](../fleet/docs/f11/README.md) requires a durable `STARTING` transition that excludes expiry/cancellation release intents, a stable handoff tuple, and recovery through receipts. It proposes v3 assignment control/release and `fleet.handoff`; neither is available today. The current public API and reservation events are unchanged. Owner-specific start coordination endpoints with Rentals remain an integration prerequisite.
