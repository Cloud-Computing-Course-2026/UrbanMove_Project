# ADR-09 — Resiliencia y tolerancia a fallos

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | DevOps y operaciones |
| **Patrones** | Circuit Breaker, Retry, Bulkhead, Timeout |
| **Relacionados** | ADR-03, ADR-08, ADR-12, ADR-18 |

### Contexto

Los fallos de red y la indisponibilidad temporal de servicios son inevitables en sistemas distribuidos.

### Decisión

Incorporar mecanismos de resiliencia independientes del proveedor:

| Mecanismo | Finalidad |
|---|---|
| Timeout | Limitar el tiempo de espera |
| Retry con backoff y jitter | Recuperar fallos transitorios |
| Circuit Breaker | Evitar llamadas repetidas a un servicio no disponible |
| Bulkhead | Aislar recursos y evitar fallos en cascada |
| DLQ | Gestionar mensajes no procesables |
| Health checks | Detectar instancias no saludables |
| Idempotencia | Evitar efectos duplicados |

Resilience4j es una opción para Java. Las capacidades específicas de infraestructura complementarán estas defensas, no las sustituirán.

El [ADR-24](ADR-24-estrategia-de-pruebas.md) define los casos con los que se comprueban estos mecanismos. Su aceptación no ratifica este ADR.

### Justificación

Los servicios deben soportar fallos independientemente del entorno donde estén desplegados.

### Alternativas consideradas

Reintentos ilimitados, dependencia exclusiva de mecanismos AWS y propagación indiscriminada de errores.

### Consecuencias

Exige dimensionar límites, tiempos de espera y políticas de recuperación; los reintentos no deben aplicarse sin más a operaciones no idempotentes.

### Criterio de aceptación

Provocar la caída temporal de un servicio y verificar que no desencadena un fallo generalizado de UrbanMove.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
