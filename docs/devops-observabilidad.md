# DevOps y observabilidad

ADR-05 propone OpenTelemetry y W3C Trace Context. ADR-07 propone construir y probar por componente, generar imágenes OCI inmutables y promover el mismo artefacto entre entornos. El [ADR-06 aceptado](adr/ADR-06-infraestructura-como-codigo-modular.md) fija infraestructura Terraform para Docker y AWS, con implementación y verificación pendientes. Las propuestas completas de ADR-05/07 conservan sus estados. Véase el [registro](adr/README.md).

Identidad y Viajes incorporan correlación, logs estructurados y métricas Actuator/Prometheus. Sus guías describen workflows y pruebas. Un workflow requiere evidencia de ejecución para acreditar una validación. El colector OpenTelemetry y el cambio de exportador siguen pendientes de verificación.

Propagar contexto HTTP y asíncrono, observar latencia, errores, duplicados y antigüedad de outbox. Evitar credenciales y datos personales en logs. Los contratos actuales emplean nombres distintos para correlación y requieren traducción acordada.

[ADR-13](adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) exige detectar automáticamente incompatibilidades en OpenAPI, AsyncAPI y JSON Schema. [ADR-16](adr/ADR-16-arquitectura-hexagonal.md) exige verificar las dependencias del núcleo. Incorporar controles negativos para probar ambos mecanismos. La [guía de verificación](pruebas-y-demostracion.md#verificación-de-contratos-estados-y-dependencias) identifica la evidencia pendiente. ADR-05 y ADR-07 siguen propuestos.

El [plan](plan-implementacion.md) incorpora validaciones Terraform desde E1 y despliegues revisados por PR, con separación de estados, permisos y entornos y aprobación explícita para producción conforme al ADR-06. Los workflows actuales no acreditan un pipeline Terraform implementado. Los criterios INF-09 e INF-12 se verifican con evidencia propia; el arranque de colectores o la mera existencia del workflow no los da por superados.
