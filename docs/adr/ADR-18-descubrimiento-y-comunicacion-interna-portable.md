# ADR-18 — Descubrimiento y comunicación interna portable

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Infraestructura |
| **Estándares** | DNS, HTTP, HTTPS |
| **Relacionados** | ADR-01, ADR-03, ADR-09, ADR-19 |

### Contexto

Las instancias cambian de dirección IP por escalado, despliegue y recuperación de fallos.

### Decisión

Utilizar nombres lógicos de servicio y mecanismos configurables de descubrimiento; no codificar IP estáticas ni APIs propietarias de descubrimiento en los casos de uso.

| Entorno | Implementación |
|---|---|
| Local | DNS de Docker Compose |
| AWS | ECS Service Connect |
| Kubernetes | DNS y Services |
| Infraestructura propia | Consul o DNS interno |

Ejemplo de URL configurable dentro de una red de contenedores:

```text
http://flota:8080
```

### Justificación

Permite sustituir la red y el sistema de despliegue sin modificar consumidores.

### Alternativas consideradas

IPs estáticas, URLs cloud incrustadas y SDK propietarios utilizados directamente por la aplicación para descubrir servicios.

### Consecuencias

Configuración de DNS, conectividad, seguridad y resolución de nombres específica por entorno.

### Criterio de aceptación

Reemplazar una instancia de Flota y verificar que Reservas continúa comunicándose con ella sin modificaciones de código.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
