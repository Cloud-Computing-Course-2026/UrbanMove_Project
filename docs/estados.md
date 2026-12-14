# Estados del recurso, reservas y viajes

ADR-14 propone máquinas de estados explícitas y asignación con propietario autoritativo. Sus estados orientativos requieren ratificación. La tabla siguiente conserva el catálogo de recursos previsto por el repositorio. La disponibilidad distribuida sigue pendiente de integración. Véase el [registro ADR](adr/README.md).

## Catálogo de recursos

| Estado | Significado | Transición disparada por |
| :--- | :--- | :--- |
| `AVAILABLE` | Se puede reservar o usar | Devolución de viaje, cancelación/expiración o fin de mantenimiento |
| `RESERVED` | Bloqueado temporalmente por reserva | `VehicleReserved` |
| `IN_USE` | Viaje activo en curso | `RideStarted` |
| `LOW_BATTERY` | Batería baja (<20%) pendiente de retirada | `VehicleBatteryLow` |
| `WITHDRAWN` | Retirado temporalmente de la vía pública | `VehicleWithdrawnForMaintenance` |
| `CHARGING` | En proceso de recarga eléctrica | Orden de recarga en taller |
| `REPAIRING` | En reparación de avería mecánica | Orden de reparación |
| `READY_FOR_SERVICE` | Revisión técnica superada, listo para calle | Fin de intervención en taller |
| `RETIRED` | Baja administrativa definitiva | Invalidez técnica / fin de vida útil |

## Reservas y viajes

El SQL de Reservas usa PENDING, CONFIRMED, CANCELLED y EXPIRED. Su controlador actual devuelve 501 y debe implementar las transiciones. ADR-14 propone Pendiente, Confirmada, Consumida, Cancelada y Caducada. Acordar equivalencias y el consumo de la reserva antes de cambiar contratos.

La demo de Viajes usa IN_PROGRESS y FINISHED en su contrato. ADR-14 propone además fases de inicio, finalización y fallo para la coordinación distribuida. Su introducción requiere migración de estado, recuperación y pruebas.

La tarifa se fija al inicio conforme al ADR-20. Los estados de retención y liquidación del ADR-15 pertenecen al dominio económico y requieren especificación propia.
