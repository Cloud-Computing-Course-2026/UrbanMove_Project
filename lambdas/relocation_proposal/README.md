# Lambda: Propuesta de Recolocación (`relocation_proposal`)

Función serverless encargada de:
- Analizar el balance de oferta y demanda por zona desde el Data Mart de demanda.
- Si una zona tiene menos de 3 recursos disponibles y más de 10 señales de demanda, busca zonas con exceso del mismo tipo (>5) y genera una orden de recolocación justificada en `relocations`.

## Estado y portabilidad

Handler esqueleto. Los umbrales descritos son propuestas pendientes de ratificación. El [ADR-19](../../docs/adr/ADR-19-independencia-del-proveedor-cloud.md) exige concentrar Boto3 y los disparadores en adaptadores sustituibles. Consultar [funciones](../../docs/funciones.md) y [despliegue](../../docs/despliegue.md) para contratos, variables y diferencias de configuración.
