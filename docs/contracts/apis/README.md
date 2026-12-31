# Contratos HTTP

Los contratos actuales se mantienen junto al servicio propietario.

| Servicio | Fuente |
| --- | --- |
| Identidad | [OpenAPI](../../../applications/services/users/src/main/resources/static/openapi.yaml) |
| Flota | [Fleet v3](../../../applications/services/fleet/src/main/resources/static/openapi.yaml) and [handoff protocol](../../../applications/services/fleet/docs/f11/README.md). All 17 operations require authentication. |
| Viajes | [OpenAPI](../../../applications/services/rentals/src/main/resources/static/openapi.yaml) |
| Historial | [OpenAPI](../../../applications/services/history/src/main/resources/static/openapi.yaml) |
| Reservas | [OpenAPI](../../../applications/services/reservations/src/main/resources/static/openapi.yaml). Implementado, salvo la operación interna de caducidad, que responde 501 |

El [contrato del token](../../../applications/services/users/docs/contrato-token.md) define los claims y permisos que emite Identidad y cómo los valida cada servicio.

**Pending review (US-05 / US-03)** — [Fleet zone search](../../../applications/services/fleet/docs/zone-search/README.md) and [Geolocation membership](../../../applications/services/geolocation/docs/zone-membership.yaml) are proposals only. Neither operation is available at runtime.

[ADR-13](../../adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) exige definir el contrato antes de implementar y comprobar su compatibilidad en CI. Este índice enlaza las fuentes vigentes. Los controles automáticos completos siguen pendientes.
