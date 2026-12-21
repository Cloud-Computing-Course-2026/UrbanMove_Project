# Lambda: Expiración Automática de Reservas (`reservation_expiry`)

El handler HTTP admite invocación bajo demanda. El [modelo híbrido del ADR-06](../../../docs/adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones) prevé un planificador en Docker y EventBridge Scheduler con AWS Lambda en AWS. La frecuencia de un minuto es una propuesta. Quedan pendientes el despliegue y la propagación de fallos transitorios al adaptador de ejecución. Actualmente el handler devuelve un código de error en el cuerpo de la respuesta.

### Responsabilidad objetivo
- Conectarse al microservicio de reservas a través de su endpoint protegido interno:
  `POST /api/v1/internal/reservations/expire-timed-out`
- Proporcionar la cabecera `X-Internal-Token` para autenticación interna entre servicios.
- Provocar la transición de reservas caducadas a `EXPIRED`, liberando los vehículos a `AVAILABLE` y publicando el evento `ReservationExpired`.

## Estado y portabilidad

Invoca HTTP. La ruta interna de Reservas aún debe implementarse y la programación requiere despliegue. El [ADR-19](../../../docs/adr/ADR-19-independencia-del-proveedor-cloud.md) exige concentrar Boto3 y los disparadores en adaptadores sustituibles. Consultar [funciones](../../../docs/funciones.md) y [despliegue](../../../docs/despliegue.md) para contratos, variables y diferencias de configuración.
