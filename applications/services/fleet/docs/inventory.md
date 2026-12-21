# [US-04] Microservicio de Inventario de Recursos (`inventory`)

Guía de responsabilidades de la descomposición anterior, conservada para trazabilidad. Los nombres de bases y puertos de esta ficha son históricos. El [inventario canónico](../../../../docs/propiedad-datos.md) y la [migración](../../../../docs/migracion-dominios.md) describen el estado actual.

- **Puerto de desarrollo**: 8103
- **Base de datos**: `inventory_db` (PostgreSQL)
- **Responsabilidad**: Registro de bicicletas y patinetes como activos: identificador único, tipo (BIKE, SCOOTER), fecha de compra, modelo, fabricante y estado administrativo.
- **Restricción explícita**: No gestiona disponibilidad en tiempo real ni bloqueos de reservas.
