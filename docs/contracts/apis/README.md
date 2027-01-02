# Contratos HTTP

[Fleet F10 proposal](../../../applications/services/fleet/docs/f10/README.md) documents a pending v3 addition.
F10 depends on the proposed [Analytics demand API](../../../applications/services/analytics/docs/f10/openapi.yaml),
the [Stations evidence API v1](../../../applications/services/stations/docs/f10/openapi.yaml) and
[Identity grants](../../../applications/services/users/docs/f10/README.md). Identity implements issuance in 1.3.0.

Los contratos actuales se mantienen junto al servicio propietario.

| Servicio | Fuente |
| --- | --- |
| Identidad | [OpenAPI](../../../applications/services/users/src/main/resources/static/openapi.yaml) |
| Flota | [Fleet v3](../../../applications/services/fleet/src/main/resources/static/openapi.yaml) and [handoff protocol](../../../applications/services/fleet/docs/f11/README.md). All 18 operations require authentication. |
| Viajes | [OpenAPI](../../../applications/services/rentals/src/main/resources/static/openapi.yaml) |
| Historial | [OpenAPI](../../../applications/services/history/src/main/resources/static/openapi.yaml) |
| Reservas | [OpenAPI](../../../applications/services/reservations/src/main/resources/static/openapi.yaml). Implementado |
| Geolocalización | [OpenAPI](../../../applications/services/geolocation/src/main/resources/static/openapi.yaml) del catálogo de zonas y de la comprobación de aparcamiento para Viajes |

El [contrato del token](../../../applications/services/users/docs/contrato-token.md) define los claims y permisos que emite Identidad y cómo los valida cada servicio.

**F12 (US-05 / US-03)** — [Geolocation membership](../../../applications/services/geolocation/docs/zone-membership.yaml) is implemented. [Fleet zone search](../../../applications/services/fleet/docs/zone-search/README.md) uses it in Fleet 3.1.0.

[ADR-13](../../adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) exige definir el contrato antes de implementar y comprobar su compatibilidad en CI. Este índice enlaza las fuentes vigentes. Los controles automáticos completos siguen pendientes.
