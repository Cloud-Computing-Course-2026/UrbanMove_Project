# Eventos y contratos

ADR-03 y ADR-13 proponen APIs y eventos con contratos abiertos, versionado semántico, JSON Schema y CloudEvents. La adopción de un sobre común requiere migración compatible de productores y consumidores. Véase el [registro ADR](adr/README.md).

## Entrega fiable propuesta

Para los nuevos contratos, incluir origen, identificador estable, tipo versionado, versión de esquema, instante, agregado, versión del agregado y correlación. Los adaptadores deben conservar el identificador original al cambiar de transporte o reprocesar un mensaje.

El productor guarda el cambio y el evento en una transacción local (Outbox). El publicador reintenta hasta recibir confirmación del intermediario. El consumidor registra conjuntamente la deduplicación por origen e identificador (Inbox) y el efecto local antes de confirmar la recepción. Una proyección descarta versiones ya aplicadas y, ante saltos, reconstruye el estado desde la API del propietario. Definir reintentos limitados, cola de mensajes fallidos y reproceso por consumidor.

## Contratos actuales

| Productor | Formato de referencia |
| --- | --- |
| Viajes | eventId, timestamp, source, type, schemaVersion, correlationId y data, según su [JSON Schema](../services/rentals/docs/events.schema.json) |
| Reservas | eventId y eventType con campos planos, según el [AsyncAPI propuesto](contracts/asyncapi-reservations.yml). Publicación pendiente de implementación |
| Identidad | UserRegistered mediante outbox, según el [contrato documentado](../services/users/README.md) |

El catálogo previo usaba nombres snake_case. Estos formatos requieren traducción explícita. El nombre AlquilerFinalizado del ADR-03 es un ejemplo conceptual que debe mapearse a RideFinished al concretar el contrato.

Entrega, orden, reintentos, retención y deduplicación se especificarán por canal. Cada consumidor tendrá suscripción propia. SQS requiere topología de distribución si varios consumidores deben recibir el mismo evento. CloudEvents y la intercambiabilidad de transportes siguen pendientes de verificación.

## Catálogo funcional previsto
1. `UserRegistered`: Alta de usuario y creación de perfil.
2. `VehiclePurchased`: Incorporación de nuevo vehículo (acquisitions).
3. `VehicleReserved`: Creación de reserva sobre recurso disponible (reservations).
4. `ReservationCancelled`: Cancelación voluntaria por el usuario (reservations).
5. `ReservationExpired`: Reserva liberada automáticamente por timeout (reservations).
6. `RideStarted`: Inicio de viaje (rides).
7. `RideFinished`: Fin de trayecto y cálculo de coste (rides).
8. `VehicleBatteryLow`: Alerta de batería baja (<20%) (telemetry).
9. `VehicleWithdrawnForMaintenance`: Recurso retirado a taller (maintenance).
10. `VehicleReturnedToService`: Recurso devuelto a la calle en estado AVAILABLE (maintenance).
11. `DemandHotspotDetected`: Alerta de sobredemanda en una zona (analytics).
12. `RelocationOrderCreated`: Orden de traslado creada (relocations).
13. `RelocationOrderCompleted`: Traslado de vehículos finalizado (relocations).
