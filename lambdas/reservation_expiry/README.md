# Lambda: Expiración Automática de Reservas (`reservation_expiry`)

Handler HTTP preparado para ejecución bajo demanda. La programación con EventBridge cada minuto es una opción de despliegue pendiente.

### Responsabilidad objetivo
- Conectarse al microservicio de reservas a través de su endpoint protegido interno:
  `POST /api/v1/internal/reservations/expire-timed-out`
- Proporcionar la cabecera `X-Internal-Token` para autenticación interna entre servicios.
- Provocar la transición de reservas caducadas a `EXPIRED`, liberando los vehículos a `AVAILABLE` y publicando el evento `ReservationExpired`.

## Estado y portabilidad

Invoca HTTP. La ruta interna de Reservas aún debe implementarse y la programación requiere despliegue. El [ADR-19](../../docs/adr/ADR-19-independencia-del-proveedor-cloud.md) exige concentrar Boto3 y los disparadores en adaptadores sustituibles. Consultar [funciones](../../docs/funciones.md) y [despliegue](../../docs/despliegue.md) para contratos, variables y diferencias de configuración.
