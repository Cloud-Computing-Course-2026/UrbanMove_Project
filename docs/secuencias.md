# Secuencias funcionales

Flujos del diseño propuesto por ADR-03, ADR-08, ADR-14 y ADR-15 del [registro](adr/README.md). Su ejecución completa requiere servicios y contratos integrados.

## Reserva y retención propuestas

1. El cliente solicita reserva con identidad y clave idempotente.
2. La coordinación persistente solicita asignación al propietario autoritativo del vehículo.
3. Monedero retiene el importe previsto.
4. Reservas confirma estado local y publica mediante outbox.
5. Un fallo provoca liberación y compensación, con reintentos y reconciliación.

Flota es propietaria de asignación. Las transiciones distribuidas y la semántica de mensajes siguen pendientes de implementación y aceptación. El SQL de Reservas aporta restricciones locales. Su controlador actual devuelve 501.

## Inicio y fin de viaje

La demo reclama mediante MobilityGateway, persiste viaje y evento en transacción local y publica después mediante outbox. El adaptador demo participa en esa transacción. La integración remota requiere saga y compensaciones. Al finalizar aplica la tarifa conservada del ADR-20. La liquidación de monedero está propuesta en ADR-15.

## Mantenimiento y recolocación

Telemetría produce señales normalizadas. La detección crea una orden idempotente, el operario registra intervención y el propietario de disponibilidad reincorpora el recurso. Los indicadores del lago alimentan propuestas de recolocación. Detección y recolocación tienen handlers de demostración pendientes de lógica funcional.
