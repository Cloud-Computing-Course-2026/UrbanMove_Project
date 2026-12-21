# [US-12] Microservicio de Adquisiciones (`acquisitions`)

Guía de responsabilidades de la descomposición anterior, conservada para trazabilidad. Los nombres de bases y puertos de esta ficha son históricos. El [inventario canónico](../../../../docs/propiedad-datos.md) y la [migración](../../../../docs/migracion-dominios.md) describen el estado actual.

Responsabilidad prevista en el catálogo actual. El diseño objetivo y la migración con los 13 dominios adoptados se describen en la [arquitectura](../../../../docs/arquitectura.md) y el [registro ADR](../../../../docs/adr/README.md). La implementación y sus garantías requieren verificación por servicio.

- **Puerto de desarrollo**: 8111
- **Base de datos**: `urbanmove_acquisitions` (PostgreSQL)
- **Responsabilidad**: Registro de compras de lotes de vehículos a proveedores, costes de adquisición y emisión del evento `VehiclePurchased` para que `inventory` y analítica reconozcan los nuevos activos.

## Dominio adoptado

Esta carpeta se integra en **Flota** conforme al ADR-01. Los nombres, puertos y comandos anteriores describen la implementación existente. La [tabla de propiedad](../../../../docs/propiedad-datos.md) guía la migración de responsabilidades y datos al catálogo de 13 dominios.
