# ADR-01 — Microservicios y contenerización portable

| Campo | Valor |
|---|---|
| **Estado** | Aceptado; implementación y verificación pendientes |
| **Área** | Desarrollo y arquitectura software |
| **Principios** | Bajo acoplamiento, alta cohesión, escalabilidad |
| **Relacionados** | ADR-06, ADR-16, ADR-17, ADR-19 |

### Aceptación

El 14 de diciembre de 2026 se acepta esta decisión por instrucción del usuario de resolver dominios, persistencia y marts dando prioridad al registro ADR. La aceptación fija el diseño y requiere implementar y verificar su migración. Los productos de las tablas de alternativas siguen siendo opciones técnicas.

### Contexto

UrbanMove necesita gestionar dominios con responsabilidades, ciclos de vida, requisitos de escalabilidad y necesidades de persistencia distintos.

### Decisión

Adoptar una arquitectura de microservicios independientes, preferentemente sin estado (*stateless*), empaquetados en imágenes compatibles con OCI. Cada microservicio tendrá su propio ciclo de construcción, pruebas, versionado y despliegue. Los trece microservicios del [catálogo de dominios](../arquitectura.md#catálogo-de-dominios) constituyen la descomposición funcional adoptada. El software no dependerá de un orquestador concreto.

### Alcance de los dominios

Las 15 carpetas previas se migrarán a los 13 dominios adoptados. Perfiles e identidad se agrupan en Usuarios; inventario, disponibilidad, adquisiciones y recolocación en Flota; incidencias en Mantenimiento. Historial es un servicio propio, con las proyecciones de usuario y de vehículo, según el [ADR-22](ADR-22-historial-como-microservicio-independiente.md). Estaciones gestiona aparcamientos y capacidad; Geolocalización gestiona zonas, geocercas y posición. La [tabla de propiedad](../propiedad-datos.md) fija la correspondencia operativa de transición. Monedero, Tarifas y Administración tienen dominio propio.

### Implementaciones posibles

| Entorno | Implementación |
|---|---|
| Contenerización | Docker / OCI |
| AWS inicial | ECS Fargate |
| Azure | Azure Container Apps |
| Google Cloud | Cloud Run o GKE |
| Infraestructura propia | Kubernetes, Docker o Podman |
| Desarrollo local | Docker Compose |

### Justificación

Permite desplegar, actualizar y escalar servicios independientemente y evita que el ciclo de vida de una funcionalidad condicione al resto.

### Alternativas consideradas

Monolito tradicional y agrupación de todos los microservicios en un mismo contenedor, descartados para la arquitectura objetivo. Un monolito modular sigue siendo una alternativa razonable si se demostrase que el coste de la distribución es desproporcionado.

### Consecuencias

Aumenta la autonomía, pero también la complejidad operativa, las comunicaciones de red y la necesidad de gestionar fallos distribuidos.

### Criterio de aceptación

Ejecutar la misma imagen OCI en dos entornos de despliegue diferentes sin recompilar ni modificar el código de negocio.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
