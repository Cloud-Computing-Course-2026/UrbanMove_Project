# DevOps y observabilidad

ADR-05 propone OpenTelemetry y W3C Trace Context. ADR-07 propone construir y probar por componente, generar imágenes OCI inmutables y promover el mismo artefacto entre entornos. ADR-06 propone infraestructura versionada por proveedor. Véase el [registro](adr/README.md).

Identidad y Viajes incorporan correlación, logs estructurados y métricas Actuator/Prometheus. Sus guías describen workflows y pruebas. Un workflow requiere evidencia de ejecución para acreditar una validación. El colector OpenTelemetry y el cambio de exportador siguen pendientes de verificación.

Propagar contexto HTTP y asíncrono, observar latencia, errores, duplicados y antigüedad de outbox. Evitar credenciales y datos personales en logs. Los contratos actuales emplean nombres distintos para correlación y requieren traducción acordada.

La aceptación incluye detectar incompatibilidades de OpenAPI/AsyncAPI/JSON Schema, construir fuera de CI, desplegar la misma imagen y observar una operación en dos destinos mediante configuración de exportadores.
