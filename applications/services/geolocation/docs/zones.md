# [US-03] Microservicio de Catálogo de Zonas (`zones`)

Guía de responsabilidades de la descomposición anterior, conservada para trazabilidad. Los nombres de bases y puertos de esta ficha son históricos. El [inventario canónico](../../../../docs/propiedad-datos.md) y la [migración](../../../../docs/migracion-dominios.md) describen el estado actual.

Responsabilidad prevista en el catálogo actual. El diseño objetivo y la migración con los 13 dominios adoptados se describen en la [arquitectura](../../../../docs/arquitectura.md) y el [registro ADR](../../../../docs/adr/README.md). La implementación y sus garantías requieren verificación por servicio.

- **Puerto de desarrollo**: 8102
- **Base de datos**: `urbanmove_zones` (PostgreSQL)
- **Responsabilidad**: Catálogo maestro de zonas operativas de la ciudad, metadatos geográficos (límites/bounding box), capacidad máxima teórica y restricciones de aparcamiento.

## Migración al catálogo adoptado

Estaciones recibe aparcamientos, capacidad y ocupación. Geolocalización recibe zonas, geocercas y posición de recursos. La [tabla de propiedad](../../../../docs/propiedad-datos.md) documenta esta distribución conforme al ADR-01.
