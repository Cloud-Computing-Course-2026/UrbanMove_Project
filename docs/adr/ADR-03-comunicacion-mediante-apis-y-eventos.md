# ADR-03 — Comunicación mediante APIs y eventos

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Integración y comunicaciones |
| **Estándares** | REST, HTTP, CloudEvents |
| **Relacionados** | ADR-08, ADR-13, ADR-18, ADR-19 |

### Contexto

Los microservicios necesitan intercambiar información manteniendo bajo acoplamiento temporal y tecnológico.

### Decisión

Combinar comunicación síncrona mediante APIs REST con comunicación asíncrona basada en eventos. La mensajería se abstraerá mediante puertos de aplicación que permitan sustituir el proveedor. Los contratos definirán garantías de entrega, orden, reintentos, duplicados y tratamiento de errores. Cuando corresponda, los consumidores serán idempotentes bajo un modelo de entrega *al menos una vez*.

**Ejemplo síncrono:** Reservas consulta a Flota mediante una API REST.

**Ejemplo asíncrono:** Alquileres publica `AlquilerFinalizado`, consumido por Monedero, Notificaciones y Analítica.

| Implementación inicial | Alternativas |
|---|---|
| EventBridge + SQS | Kafka / RabbitMQ |

Para el primer despliegue Docker/AWS prevalece la selección aceptada en [ADR-06](ADR-06-infraestructura-como-codigo-modular.md): RabbitMQ local y Amazon MQ para RabbitMQ en AWS. EventBridge/SQS conserva su condición de alternativa pendiente de adaptador y pruebas. Esta referencia actualiza el contexto de infraestructura sin ratificar la propuesta completa de comunicación de este ADR.

### Justificación

Reduce dependencias directas y permite sustituir los mecanismos de transporte.

### Alternativas consideradas

Comunicación exclusivamente síncrona y utilización de formatos propietarios de EventBridge como contratos de dominio.

### Consecuencias

Introduce consistencia eventual y mayor complejidad de trazabilidad y recuperación de operaciones.

### Criterio de aceptación

Ejecutar pruebas de integración utilizando dos implementaciones de mensajería que satisfagan las mismas garantías contractuales.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
