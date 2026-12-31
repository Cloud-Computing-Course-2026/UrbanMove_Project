# Estados del recurso, reservas y viajes

La fuente de las transiciones, estados terminales e invariantes es [ADR-14](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md). Esta guía describe la diferencia con el código actual y cómo interpretar el catálogo funcional anterior.

## Transiciones de Flota

Flota permite registrar (`AVAILABLE`), asignar (`ASSIGNED`) y dar de baja definitivamente (`RETIRED`). Admite edición y baja condicionada a cierre técnico en vehículos `WITHDRAWN`. Mantiene `ACTIVE` y `RELEASED` para la asignación. La [tabla de transiciones aceptada](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md#flota) rige la [retirada y reincorporación](../applications/services/fleet/README.md#inmovilización-y-reincorporación) implementadas en F05. Una orden durante la asignación mantiene `ASSIGNED` con `pendingWithdrawal=true`. La liberación pasa directamente a `WITHDRAWN` si hay retirada pendiente y a `AVAILABLE` en caso contrario.

Si la liberación se confirma primero y la orden de retirada pierde la carrera por versión, volver a leer el estado y aplicar la orden sobre la versión vigente. Si la orden se confirmó primero, comprobar en la misma transacción de liberación que no se genera disponibilidad intermedia.

La retirada requiere una orden de Mantenimiento. El cierre de una intervención y la reincorporación requieren la misma referencia vigente. La baja de un vehículo retirado exige confirmar el cierre técnico sin reincorporarlo. Los reintentos se rigen por la [especificación de Flota](../applications/services/fleet/docs/especificacion.md#concurrencia-y-reintentos).

## Catálogo de recursos

El catálogo siguiente orienta la integración futura. Las fases de reserva y viaje, las señales de batería y el progreso de taller proceden de sus respectivos dominios. No se presupone que sustituyan a `ASSIGNED` ni que todo el catálogo esté implementado en la API de Flota.

| Estado | Significado | Transición disparada por |
| :--- | :--- | :--- |
| `AVAILABLE` | Recurso asignable | Alta, reincorporación o liberación sin retirada pendiente |
| `RESERVED` | Bloqueado temporalmente por reserva | `VehicleReserved` |
| `IN_USE` | Viaje activo en curso | `RideStarted` |
| `LOW_BATTERY` | Batería baja (<20%) pendiente de retirada | `VehicleBatteryLow` |
| `WITHDRAWN` | Retirado temporalmente | Retirada inmediata o liberación con orden de retirada pendiente |
| `CHARGING` | En proceso de recarga eléctrica | Orden de recarga en taller |
| `REPAIRING` | En reparación de avería mecánica | Orden de reparación |
| `READY_FOR_SERVICE` | Revisión técnica superada, listo para calle | Fin de intervención en taller |
| `RETIRED` | Baja administrativa definitiva | Invalidez técnica / fin de vida útil |

## Reservas y viajes

Reservas implementa en su dominio y en su base la [máquina de Reservas](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md#reservas), con una reserva activa por usuario y por vehículo durante PENDING, CONFIRMED y STARTING. Conserva la clave interna numérica junto al UUID público. STARTING y CONSUMED no se usarán hasta integrar Viajes. La API pública ya los aplica. La operación interna de caducidad pasa las vencidas a EXPIRED y nunca toca una reserva en STARTING.

La demo de Viajes expone IN_PROGRESS y FINISHED. Introducir STARTING, FINISHING y FAILED en la integración remota según la [máquina de Viajes](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md#viajes). Validar la transición de los consumidores conforme a [ADR-13](adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) antes de ampliar el conjunto de estados expuestos.

La tarifa se fija al inicio conforme al ADR-20. Los estados de retención y liquidación del ADR-15 pertenecen al dominio económico y requieren especificación propia.

## Proposed F11 handoff state

The [F11 proposal](../applications/services/fleet/docs/f11/README.md) introduces receipt phases `PREPARED`, `TRANSFERRED` and `ABORTED`. They describe the handoff, not new vehicle or assignment statuses: vehicle remains `ASSIGNED`, assignment remains `ACTIVE` until explicit release. These phases are not implemented.
