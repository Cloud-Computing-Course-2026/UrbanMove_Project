# ADR-13 — Versionado de APIs y contratos abiertos

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Desarrollo y arquitectura software |
| **Estándares** | OpenAPI, AsyncAPI, JSON Schema, CloudEvents |
| **Relacionados** | ADR-03, ADR-17, ADR-18, ADR-19 |

### Contexto

Los microservicios deben evolucionar independientemente sin romper compatibilidad con los consumidores.

### Decisión

Adoptar *contract-first* con contratos abiertos, versionados y almacenados en el repositorio. Validar la compatibilidad durante la integración continua.

| Tipo | Estándar |
|---|---|
| API REST | OpenAPI 3.x |
| Comunicación asíncrona | AsyncAPI |
| Validación de mensajes | JSON Schema |
| Formato de eventos | CloudEvents |
| Versionado | Versionado semántico |

### Justificación

Los servicios dependen de interfaces explícitas en lugar de implementaciones internas o formatos propietarios.

### Alternativas consideradas

APIs sin contratos formales, eventos sin esquema y formatos internos de EventBridge usados como contrato del dominio.

### Consecuencias

Se deben mantener las especificaciones, controlar las versiones y gestionar compatibilidad hacia atrás.

### Criterio de aceptación

Detectar automáticamente cambios incompatibles en APIs y eventos antes de desplegarlos.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
