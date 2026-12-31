# Secuencias funcionales

Las secuencias aplican [ADR-14](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md). El transporte lógico, la saga y la retención económica de ADR-03, ADR-08 y ADR-15 siguen propuestos. Los recorridos distribuidos requieren implementación y pruebas.

## Reserva y retención propuestas

1. El cliente solicita reserva con identidad y clave idempotente.
2. La coordinación persistente solicita asignación al propietario autoritativo del vehículo.
3. Monedero retiene el importe previsto.
4. Reservas confirma estado local y publica mediante outbox.
5. Un fallo provoca liberación y compensación, con reintentos y reconciliación.

Flota es propietaria de asignación y dispone de [operaciones locales atómicas e idempotentes](../applications/services/fleet/README.md). Las transiciones aceptadas requieren implementación. Queda acordar la semántica de los mensajes concretos. Reservas aporta restricciones locales y [coordina la asignación con Flota](../applications/services/reservations/README.md#llamadas-a-flota).

## Inicio y fin de viaje

La demo reclama mediante MobilityGateway, persiste viaje y evento en transacción local y publica después mediante outbox. El adaptador demo participa en esa transacción. La integración remota requiere saga y compensaciones. Al finalizar aplica la tarifa conservada del ADR-20. La liquidación de monedero está propuesta en ADR-15.

### Coordinación remota pendiente de implementación

Reservas adquiere el derecho de inicio mediante la transición condicional a STARTING. Viajes utiliza la misma asignación y comprueba la autorización de apertura. Tras confirmar la apertura, transferir el control sin liberar el activo. Persistir el avance en cada propietario para reanudarlo tras una caída. El consumo de la reserva y la activación del viaje requieren apertura y transferencia confirmadas. Ante falta de acuse, conservar la exclusión y reconciliar. Aplicar las [reglas de recuperación](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md#recuperación-y-migración).

Al confirmar el cierre físico, terminar el viaje y calcular el coste con la tarifa capturada al inicio. Si falla el cobro, registrar y conciliar el importe pendiente por separado. Como ejemplo, con 25 € y una retención de 10 € quedan 15 € disponibles. Liquidar 6 € y liberar el resto deja 19 € sin retención. Representar importes en céntimos. La duración de la reserva, los importes y la política de deuda requieren acuerdo.

## Mantenimiento y recolocación

Telemetría produce señales normalizadas. La detección crea una orden idempotente, el operario registra intervención y el propietario de disponibilidad reincorpora el recurso. Los indicadores del lago alimentan propuestas de recolocación. Detección y recolocación tienen handlers de demostración pendientes de lógica funcional.

## F11 protocol proposal

The [Fleet handoff contract](../applications/services/fleet/docs/f11/README.md) specifies the pending distributed sequence: Reservations claims STARTING, Fleet persists PREPARED and prevents release, Rentals confirms opening, then Fleet transfers the same assignment. Definitive abort requires that the opening intent cannot execute later. The proposal and its v3 cutover require implementation and integration evidence.
