# ADR-08 — Consistencia y transacciones distribuidas

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Desarrollo y arquitectura software |
| **Patrones** | Saga, Transactional Outbox, Inbox, Idempotency |
| **Relacionados** | ADR-03, ADR-09, ADR-14, ADR-15, ADR-17 |

### Contexto

Reservar un vehículo puede implicar Reservas, Flota y Monedero, cada uno con datos propios. No existe una única transacción de base de datos que abarque todos los servicios.

### Decisión

Utilizar el patrón Saga para coordinar transacciones locales y operaciones compensatorias. Emplear Transactional Outbox e Inbox donde sea preciso para publicación fiable, deduplicación y recuperación. Coordinar Sagas mediante componentes de aplicación independientes del proveedor cloud.

**Ejemplo de reserva:**

1. Reservas recibe la solicitud.
2. Flota bloquea el vehículo.
3. Monedero retiene el importe previsto.
4. Reservas confirma la reserva.
5. Si falla la retención, se libera el vehículo y se cancela la reserva.

### Justificación

Mantiene autonomía y permite alcanzar consistencia de negocio sin transacciones globales.

### Alternativas consideradas

2PC como mecanismo general y dependencia obligatoria de AWS Step Functions.

### Consecuencias

Consistencia eventual, estados intermedios, compensaciones y recuperación de operaciones incompletas.

### Criterio de aceptación

Inyectar fallos en cualquier paso y comprobar que no quedan vehículos bloqueados indefinidamente, reservas duplicadas ni retenciones incorrectas.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
