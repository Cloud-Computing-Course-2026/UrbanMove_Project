# Tolerancia a fallos y escalabilidad

ADR-08 y ADR-09 proponen sagas, outbox/inbox, idempotencia, timeouts, reintentos con backoff y jitter, circuit breaker, aislamiento de recursos y colas de mensajes fallidos. ADR-01 adopta escalado independiente. Véase el [registro](adr/README.md).

Identidad y Viajes implementan outbox y publicación RabbitMQ con posibles duplicados. Cada consumidor necesita su cola y deduplicación. La confirmación del broker acredita recepción en transporte. La recuperación de efectos de negocio requiere seguimiento propio. Viajes procesa un evento por tick y conserva bloqueo durante el envío. Throughput, retención y fallos persistentes requieren revisión.

Reservas repite las llamadas a Flota con la misma operación y [recupera lo pendiente](../applications/services/reservations/README.md#llamadas-a-flota) con varias réplicas. Su [publicador](../applications/services/reservations/README.md#publicación) reclama cada evento, lo envía sin transacción abierta y lo reintenta con esperas de hasta 60 s. Analítica tiene cola y DLQ propias y reconstrucción idempotente. La coordinación distribuida y los demás tratamientos de mensajes fallidos requieren implementación y pruebas por flujo.

La aceptación exige caídas del broker, respuestas perdidas, reentregas, reinicios entre commit y publicación, compensaciones fallidas y recuperación persistida. Las pruebas concurrentes deben ejecutarse con PostgreSQL. ADR-12 propone RTO de 4 horas y RPO de 1 hora, sujetos a medición mediante restauración.
