# [US-09] Microservicio de Incidencias (`incidents`)

Guía de responsabilidades de la descomposición anterior, conservada para trazabilidad. Los nombres de bases y puertos de esta ficha son históricos. El [inventario canónico](../../../../docs/propiedad-datos.md) y la [migración](../../../../docs/migracion-dominios.md) describen el estado actual.

Responsabilidad prevista en el catálogo actual. El diseño objetivo y la migración con los 13 dominios adoptados se describen en la [arquitectura](../../../../docs/arquitectura.md) y el [registro ADR](../../../../docs/adr/README.md). La implementación y sus garantías requieren verificación por servicio.

- **Puerto de desarrollo**: 8108
- **Base de datos**: `urbanmove_incidents` (PostgreSQL)
- **Responsabilidad**: Registro, clasificación y gestión del ciclo de vida de incidencias sobre la flota (averías mecánicas, vandalismo, desaparición, bloqueo).
- **Regla crítica**: Si se marca como crítica (ej. fallo de frenos), solicita la retirada inmediata del recurso.

## Dominio adoptado

Esta carpeta se integra en **Mantenimiento** conforme al ADR-01. Los nombres, puertos y comandos anteriores describen la implementación existente. La [tabla de propiedad](../../../../docs/propiedad-datos.md) guía la migración de responsabilidades y datos al catálogo de 13 dominios.
