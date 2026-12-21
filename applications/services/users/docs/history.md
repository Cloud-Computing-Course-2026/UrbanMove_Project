# Microservicio de Historial (`history`)

Guía de responsabilidades de la descomposición anterior, conservada para trazabilidad. Los nombres de bases y puertos de esta ficha son históricos. El [inventario canónico](../../../../docs/propiedad-datos.md) y la [migración](../../../../docs/migracion-dominios.md) describen el estado actual.

Responsabilidad prevista en el catálogo actual. El diseño objetivo y la migración con los 13 dominios adoptados se describen en la [arquitectura](../../../../docs/arquitectura.md) y el [registro ADR](../../../../docs/adr/README.md). La implementación y sus garantías requieren verificación por servicio.

Microservicio transaccional desarrollado en **Java 17 con Spring Boot y Maven**.
Base de datos aislada: `urbanmove_history` en PostgreSQL.

### Responsabilidad
- Registro de transacciones históricas de usuarios y trazabilidad de operaciones de movilidad urbana.

## Migración al catálogo adoptado

Historial es un servicio propio en [services/history](../../history/README.md) según el [ADR-22](../../../../docs/adr/ADR-22-historial-como-microservicio-independiente.md), que sustituye el reparto entre Usuarios y Flota del ADR-01.
