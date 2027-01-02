# Eventos y contratos

[F10 relocation events](../applications/services/fleet/docs/f10/asyncapi.yaml) are proposed and pending implementation.

[ADR-13](adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) exige contratos abiertos y versionados. Los nuevos eventos usan CloudEvents 1.0, AsyncAPI y JSON Schema. Conservar los formatos existentes mediante traducción compatible durante la transición. La estrategia de comunicación de ADR-03 y la recuperación distribuida de ADR-08 siguen propuestas.

## Entrega fiable propuesta

Para los nuevos contratos, incluir origen, identificador estable, tipo versionado, versión de esquema, instante, agregado, versión del agregado y correlación. Los adaptadores deben conservar el identificador original al cambiar de transporte o reprocesar un mensaje.

El productor guarda el cambio y el evento en una transacción local (Outbox). El publicador reintenta hasta recibir confirmación del intermediario. El consumidor registra conjuntamente la deduplicación por origen e identificador (Inbox) y el efecto local antes de confirmar la recepción. Una proyección descarta versiones ya aplicadas y, ante saltos, reconstruye el estado desde la API del propietario. Definir reintentos limitados, cola de mensajes fallidos y reproceso por consumidor.

## Contratos actuales

| Productor | Formato de referencia |
| --- | --- |
| Flota | CloudEvents 1.0, [AsyncAPI](../applications/services/fleet/src/main/resources/static/asyncapi.yaml) y [JSON Schema](../applications/services/fleet/src/main/resources/static/vehicle.v1.schema.json). [Publicador y consumidor de prueba](../applications/services/fleet/README.md#historial-y-eventos) |
| Viajes | eventId, timestamp, source, type, schemaVersion, correlationId y data, según su [JSON Schema](../applications/services/rentals/docs/events.schema.json). Conserva este sobre v1, que no es CloudEvents. Los consumen [Historial](../applications/services/history/README.md#eventos) y el lago |
| Reservas | CloudEvents 1.0, [AsyncAPI](../applications/services/reservations/src/main/resources/static/asyncapi.yaml) y [JSON Schema](../applications/services/reservations/src/main/resources/static/reservation.v1.schema.json). [Publicador con outbox](../applications/services/reservations/README.md#publicación). Los consumen [Historial](../applications/services/history/README.md#eventos) y el lago, que los guarda en `raw/`; los marts todavía no cuentan este tipo |
| Telemetría (propuesta) | `urbanmove.telemetry.VehiclePositionReported.v1` en CloudEvents 1.0, [AsyncAPI](../applications/services/geolocation/docs/vehicle-position/asyncapi.yaml) y [JSON Schema](../applications/services/geolocation/docs/vehicle-position/vehicle-position.v1.schema.json). Pendiente de que Telemetría lo acepte y lo publique (#11). Lo consume [Geolocalización](../applications/services/geolocation/README.md#posición-de-los-vehículos) y, como todos, el lago. Hoy solo lo publica el simulador de la demo |
| Identidad | UserRegistered mediante outbox, según el [contrato documentado](../applications/services/users/README.md) |

El catálogo previo usaba nombres snake_case. Estos formatos requieren traducción explícita. El nombre AlquilerFinalizado del ADR-03 es un ejemplo conceptual que debe mapearse a RideFinished al concretar el contrato.

Entrega, orden, reintentos, retención y deduplicación se especificarán por canal. Cada consumidor tendrá suscripción propia. SQS requiere topología de distribución si varios consumidores deben recibir el mismo evento. CloudEvents y la intercambiabilidad de transportes siguen pendientes de verificación.

## Catálogo funcional previsto

Para Flota se detallan el [sobre, los tipos y la recuperación](../applications/services/fleet/docs/especificacion.md#eventos-y-recuperación). Mantenimiento solicita la intervención y Flota publica el cambio efectivo de disponibilidad. Una liberación con retirada pendiente se comunica como un único `VehicleReleased` con estado `WITHDRAWN`. La confirmación de reserva corresponde a Reservas y se distingue de la asignación del activo.

1. `UserRegistered`: Alta de usuario y creación de perfil.
2. `VehiclePurchased` incorpora un activo de un lote de compra en Flota. [Contrato y clave de enrutamiento v2](../applications/services/fleet/docs/acquisitions.md#persistencia-y-eventos).
3. `VehicleReserved`: Creación de reserva sobre recurso disponible (reservations).
4. `ReservationCancelled`: Cancelación voluntaria por el usuario (reservations).
5. `ReservationExpired`: Reserva liberada automáticamente por timeout (reservations).
6. `RideStarted`: Inicio de viaje (rides).
7. `RideFinished`: Fin de trayecto y cálculo de coste (rides).
8. `VehicleBatteryLow`: Alerta de batería baja (<20%) (telemetry).
9. `VehicleWithdrawnForMaintenance` registra una retirada inmediata (Flota).
10. `VehicleReturnedToService` confirma la reincorporación autorizada (Flota).
11. `DemandHotspotDetected`: Alerta de sobredemanda en una zona (analytics).
12. `RelocationOrderCreated` comunica una orden de traslado (Flota).
13. `RelocationOrderCompleted` comunica el cierre del traslado (Flota).

## Proposed F11 fact

[AssignmentHandoffChanged.v1](../applications/services/fleet/docs/f11/asyncapi.yaml) is a proposed separate Fleet assignment-control event with its [own schema](../applications/services/fleet/docs/f11/handoff.v1.schema.json). It is not emitted yet and does not widen the existing vehicle event enum. Consumers must never use it to authorize opening or release.
