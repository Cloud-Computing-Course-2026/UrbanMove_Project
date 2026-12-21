# Lambda: Propuesta de Recolocación (`relocation_proposal`)

Caso de uso Python previsto para:
- Analizar el balance de oferta y demanda por zona desde las proyecciones de demanda del mart de Movilidad, uno de los [tres marts adoptados](../../../docs/analitica.md).
- Si una zona tiene menos de 3 recursos disponibles y más de 10 señales de demanda, buscar zonas con exceso del mismo tipo (>5) y proponer una orden de recolocación al dominio Flota mediante sus contratos, sin escribir directamente en sus tablas.

## Estado y portabilidad

Handler esqueleto. Los umbrales descritos son propuestas pendientes de ratificación. El [ADR-19](../../../docs/adr/ADR-19-independencia-del-proveedor-cloud.md) exige concentrar Boto3 y los disparadores en adaptadores sustituibles. Consultar [funciones](../../../docs/funciones.md) y [despliegue](../../../docs/despliegue.md) para contratos, variables y diferencias de configuración.

El [modelo híbrido del ADR-06](../../../docs/adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones) prevé ejecución periódica mediante el planificador local o EventBridge Scheduler y AWS Lambda. Faltan la proyección por zona, su consulta por API y la entrega idempotente de propuestas a Flota.
