# Secuencias funcionales

Flujos del diseño propuesto por ADR-03, ADR-08, ADR-14 y ADR-15 del [registro](adr/README.md). Su ejecución completa requiere servicios y contratos integrados.

## Reserva y retención propuestas

1. El cliente solicita reserva con identidad y clave idempotente.
2. La coordinación persistente solicita asignación al propietario autoritativo del vehículo.
3. Monedero retiene el importe previsto.
4. Reservas confirma estado local y publica mediante outbox.
5. Un fallo provoca liberación y compensación, con reintentos y reconciliación.

Flota es propietaria de asignación y dispone de [operaciones locales atómicas e idempotentes](../services/fleet/README.md). Las transiciones distribuidas y la semántica de mensajes siguen pendientes de implementación y aceptación. El SQL de Reservas aporta restricciones locales. Su controlador actual devuelve 501.

## Inicio y fin de viaje

La demo reclama mediante MobilityGateway, persiste viaje y evento en transacción local y publica después mediante outbox. El adaptador demo participa en esa transacción. La integración remota requiere saga y compensaciones. Al finalizar aplica la tarifa conservada del ADR-20. La liquidación de monedero está propuesta en ADR-15.

### Coordinación remota propuesta

Reservas debe resolver mediante una transición condicional la carrera entre caducidad e inicio. Si gana el inicio, pasar a un estado intermedio que impida liberar el vehículo por caducidad. Consumir la reserva y activar el viaje solo tras confirmar el desbloqueo físico. Ante fallo definitivo, compensar asignación y retención. Si falta el acuse, reconciliar el estado físico antes de liberar o repetir la acción.

Al confirmar el cierre físico, terminar el viaje y calcular el coste con la tarifa capturada al inicio. Si falla el cobro, registrar y conciliar el importe pendiente por separado. Como ejemplo, con 25 € y una retención de 10 € quedan 15 € disponibles. Liquidar 6 € y liberar el resto deja 19 € sin retención. Representar importes en céntimos. La duración de la reserva, los importes y la política de deuda requieren acuerdo.

## Mantenimiento y recolocación

Telemetría produce señales normalizadas. La detección crea una orden idempotente, el operario registra intervención y el propietario de disponibilidad reincorpora el recurso. Los indicadores del lago alimentan propuestas de recolocación. Detección y recolocación tienen handlers de demostración pendientes de lógica funcional.
