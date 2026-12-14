# ADR-05 — Observabilidad mediante estándares abiertos

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | DevOps y operaciones |
| **Estándares** | OpenTelemetry, W3C Trace Context |
| **Relacionados** | ADR-09, ADR-12, ADR-19 |

### Contexto

La distribución entre múltiples microservicios dificulta localizar errores y analizar el rendimiento de operaciones completas.

### Decisión

Instrumentar los servicios con OpenTelemetry para emitir logs estructurados, métricas y trazas distribuidas. Propagar identificadores de correlación y contexto de trazabilidad; evitar datos sensibles en logs o trazas. Utilizar OpenTelemetry Collector para exportar hacia distintos destinos.

### Implementaciones posibles

- **AWS:** CloudWatch / X-Ray.
- **Alternativa:** Prometheus / Grafana para métricas; Jaeger para trazas; Loki para logs.

### Justificación

La instrumentación permanece independiente de la plataforma que recibe los datos de observabilidad.

### Alternativas consideradas

Utilizar exclusivamente SDK específicos de CloudWatch o X-Ray.

### Consecuencias

Se deben gestionar colectores, exportadores, muestreo, retención y costes de observabilidad.

### Criterio de aceptación

Visualizar una misma operación distribuida en dos plataformas de observabilidad sin modificar los casos de uso.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
