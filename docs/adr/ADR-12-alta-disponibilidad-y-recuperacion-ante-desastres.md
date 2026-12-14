# ADR-12 — Alta disponibilidad y recuperación ante desastres

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Infraestructura |
| **Objetivos propuestos** | RTO: 4 horas; RPO: 1 hora |
| **Relacionados** | ADR-06, ADR-09, ADR-19 |

### Contexto

La plataforma debe recuperarse ante fallos de contenedores, bases de datos, infraestructura y pérdida de información.

### Decisión

Definir continuidad mediante redundancia, comprobaciones de salud, replicación, copias de seguridad y procedimientos de restauración automatizados y documentados, independientes de un producto concreto.

| Objetivo | Valor de partida |
|---|---|
| RTO — tiempo máximo objetivo de recuperación | 4 horas |
| RPO — pérdida temporal máxima objetivo de datos | 1 hora |
| Despliegue redundante | Cuando sea viable |
| Copias de seguridad | Automatizadas y verificadas |
| Restauración | Procedimiento documentado y probado |

Son objetivos revisables, no garantías verificadas hasta que se ejecuten pruebas.

### Justificación

La continuidad debe expresarse en objetivos mensurables y no como una lista de productos AWS.

### Alternativas consideradas

Depender solo de snapshots propietarios sin procedimientos de exportación y restauración.

### Consecuencias

La redundancia y los backups suponen costes; AWS Academy puede limitar funciones disponibles.

### Criterio de aceptación

Ejecutar una restauración y medir RTO y RPO reales.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
