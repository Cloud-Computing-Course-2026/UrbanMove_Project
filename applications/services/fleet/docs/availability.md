# [US-05] Microservicio de Disponibilidad (`availability`)

Guía de responsabilidades de la descomposición anterior, conservada para trazabilidad. Los nombres de bases y puertos de esta ficha son históricos. El [inventario canónico](../../../../docs/propiedad-datos.md) y la [migración](../../../../docs/migracion-dominios.md) describen el estado actual.

Responsabilidad prevista en el catálogo actual. El diseño objetivo y la migración con los 13 dominios adoptados se describen en la [arquitectura](../../../../docs/arquitectura.md) y el [registro ADR](../../../../docs/adr/README.md). La implementación y sus garantías requieren verificación por servicio.

- **Puerto de desarrollo**: 8104
- **Base de datos**: `urbanmove_availability` (PostgreSQL)
- **Responsabilidad actual**. Flota controla la asignación y la disponibilidad operativa. Geolocalización gestiona la posición y las zonas. ADR-14 fija los ciclos de movilidad. La saga de ADR-08 sigue propuesta.

## Dominio adoptado

Esta ficha histórica se conserva para trazabilidad. La [tabla de propiedad](../../../../docs/propiedad-datos.md) indica los límites vigentes.
