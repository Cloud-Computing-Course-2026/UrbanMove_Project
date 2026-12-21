# [US-02] Microservicio de Perfiles de Usuario (`profiles`)

Guía de responsabilidades de la descomposición anterior, conservada para trazabilidad. Los nombres de bases y puertos de esta ficha son históricos. El [inventario canónico](../../../../docs/propiedad-datos.md) y la [migración](../../../../docs/migracion-dominios.md) describen el estado actual.

Responsabilidad prevista en el catálogo actual. El diseño objetivo y la migración con los 13 dominios adoptados se describen en la [arquitectura](../../../../docs/arquitectura.md) y el [registro ADR](../../../../docs/adr/README.md). La implementación y sus garantías requieren verificación por servicio.

- **Puerto de desarrollo**: 8101
- **Base de datos**: `urbanmove_profiles` (PostgreSQL)
- **Responsabilidad**: Gestión de datos de contacto del usuario (nombre, correo, teléfono, preferencias de transporte, bajas lógicas).
- **Restricción explícita**: No emite tokens ni valida sesiones; consume el identificador de usuario validado previamente por `identity`.

## Dominio adoptado

Esta carpeta se integra en **Usuarios** conforme al ADR-01. Los nombres, puertos y comandos anteriores describen la implementación existente. La [tabla de propiedad](../../../../docs/propiedad-datos.md) guía la migración de responsabilidades y datos al catálogo de 13 dominios.
