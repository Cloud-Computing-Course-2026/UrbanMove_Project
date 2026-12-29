# Contratos HTTP

Los contratos actuales se mantienen junto al servicio propietario.

| Servicio | Fuente |
| --- | --- |
| Identidad | [OpenAPI](../../../applications/services/users/src/main/resources/static/openapi.yaml) |
| Flota | [API v2 protegida](../../../applications/services/fleet/README.md#acceso-protegido-de-f07) en `/openapi-v2.json`. Piloto v1 aislado.  [OpenAPI](../../../applications/services/fleet/src/main/resources/static/openapi.yaml) para las once operaciones originales y [compras F09](../../../applications/services/fleet/docs/acquisitions.md) solo en v2. [Ampliaciones pendientes](../../../applications/services/fleet/docs/especificacion.md) |
| Viajes | [OpenAPI](../../../applications/services/rentals/src/main/resources/static/openapi.yaml) |
| Historial | [OpenAPI](../../../applications/services/history/src/main/resources/static/openapi.yaml) |
| Reservas | [OpenAPI](../../../applications/services/reservations/src/main/resources/static/openapi.yaml). Implementación pendiente, con respuestas 501 |

El [contrato del token](../../../applications/services/users/docs/contrato-token.md) define los claims y permisos que emite Identidad y cómo los valida cada servicio.

[ADR-13](../../adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) exige definir el contrato antes de implementar y comprobar su compatibilidad en CI. Este índice enlaza las fuentes vigentes. Los controles automáticos completos siguen pendientes.

## Proposed F11 assignment contract

Fleet owns the [handoff OpenAPI](../../../applications/services/fleet/docs/f11/openapi.yaml) and [protocol/migration proposal](../../../applications/services/fleet/docs/f11/README.md). Version 3.0.0-draft.2 proposes the complete Fleet API, with one active major version after coordinated consumer migration. It is not implemented; v2 remains the current runtime until cutover.
