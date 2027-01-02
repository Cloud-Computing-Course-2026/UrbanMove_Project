# Lambda: Propuesta de Recolocación (`relocation_proposal`)

## Proposed F10 integration

Use the scheduled occurrence in UTC to request the preceding closed 15-minute
[Analytics window](../../services/analytics/docs/f10/README.md). Persist the
window key across retries and backfill missed intervals in order. Never switch
to the latest window after a timeout. Use the same input for local and cloud
schedulers (ADR-06, ADR-19). Authenticate with the two distinct
[Identity grants](../../services/users/docs/f10/README.md).

For a null candidate finish without submitting. Otherwise PUT the candidate
proposalId in the [Fleet path](../../services/fleet/src/main/resources/static/openapi.yaml)
and send only demandWindowId, originStationId, destinationStationId and
vehicleType in the body. Treat 201 and identical 200 as success. Retry
timeouts and 503 with bounded backoff, retaining unresolved windows for
redrive. Surface conflicts for investigation without minting new IDs.
The function never accepts proposals or commands orders.

Caso de uso Python previsto para:
- Analizar el balance de oferta y demanda por zona desde las proyecciones de demanda del mart de Movilidad, uno de los [tres marts adoptados](../../../docs/analitica.md).
- Si una zona tiene menos de 3 recursos disponibles y más de 10 señales de demanda, buscar zonas con exceso del mismo tipo (>5) y proponer una orden de recolocación al dominio Flota mediante sus contratos, sin escribir directamente en sus tablas.

## Estado y portabilidad

Handler esqueleto. Los umbrales descritos son propuestas pendientes de ratificación. El [ADR-19](../../../docs/adr/ADR-19-independencia-del-proveedor-cloud.md) exige concentrar Boto3 y los disparadores en adaptadores sustituibles. Consultar [funciones](../../../docs/funciones.md) y [despliegue](../../../docs/despliegue.md) para contratos, variables y diferencias de configuración.

El [modelo híbrido del ADR-06](../../../docs/adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones) prevé ejecución periódica mediante el planificador local o EventBridge Scheduler y AWS Lambda. Faltan la proyección por zona, su consulta por API y la entrega idempotente de propuestas a Flota.
