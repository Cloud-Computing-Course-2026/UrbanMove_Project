# Contratos HTTP

Los contratos actuales se mantienen junto al servicio propietario.

| Servicio | Fuente |
| --- | --- |
| Identidad | [OpenAPI](../../../services/users/src/main/resources/static/openapi.yaml) |
| Flota | [OpenAPI](../../../services/fleet/src/main/resources/static/openapi.yaml) para las diez operaciones actuales, con catálogo, edición, baja lógica, inmovilización y reincorporación. [Ampliaciones pendientes](../../../services/fleet/docs/especificacion.md) |
| Viajes | [OpenAPI](../../../services/rentals/src/main/resources/static/openapi.yaml) |
| Historial | [OpenAPI](../../../services/history/src/main/resources/static/openapi.yaml) |
| Reservas | [Controlador esqueleto](../../../services/reservations/src/main/java/com/urbanmove/reservations/infrastructure/controller/ReservationController.java), con respuestas 501 |

[ADR-13](../../adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) exige definir el contrato antes de implementar y comprobar su compatibilidad en CI. Este índice enlaza las fuentes vigentes. Los controles automáticos completos siguen pendientes.
