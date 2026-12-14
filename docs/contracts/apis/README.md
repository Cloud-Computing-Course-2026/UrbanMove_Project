# Contratos HTTP

Los contratos actuales se mantienen junto al servicio propietario.

| Servicio | Fuente |
| --- | --- |
| Identidad | [OpenAPI](../../../services/users/src/main/resources/static/openapi.yaml) |
| Viajes | [OpenAPI](../../../services/rentals/src/main/resources/static/openapi.yaml) |
| Reservas | [Controlador esqueleto](../../../services/reservations/src/main/java/com/urbanmove/reservations/infrastructure/controller/ReservationController.java), con respuestas 501 |

ADR-13 propone contratos abiertos, versionados y comprobados en CI. Los contratos de nuevos servicios se incorporarán conforme se implementen. El catálogo de dominios se consulta en la [arquitectura](../../arquitectura.md).
