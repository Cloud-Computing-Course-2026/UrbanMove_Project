# ADR-22: Historial como microservicio independiente

- Estado: Aceptado
- Registro y aceptación: 2026-12-20, por Alba (responsable de Historial)
- Alcance: Historial (`services/history`), Usuarios, Flota y la tabla de propiedad de datos
- Relacionados: sustituye la parte del [ADR-01](ADR-01-microservicios-y-contenerizacion-portable.md) que repartía Historial entre Usuarios y Flota; aplica [ADR-13](ADR-13-versionado-de-apis-y-contratos-abiertos.md), [ADR-16](ADR-16-arquitectura-hexagonal.md) y [ADR-17](ADR-17-propiedad-y-aislamiento-de-datos.md); incidencias #40 y #28

## Contexto

El enunciado (apartado 4.1) exige Historial como microservicio independiente y no permite fusionarlo con otro. El ADR-01 lo repartía entre proyecciones de Usuarios y Flota, y la [tabla de propiedad](../propiedad-datos.md) lo recogía así. Usuarios tiene creada la tabla `user_history_events` (migración V4), sin código que la use.

Hay dos consultas distintas: la actividad de cada usuario (reservas y viajes) y la actividad operativa de cada vehículo (reservas, viajes, retiradas y mantenimiento). Flota prevé además en F06 su propia auditoría de cambios administrativos por vehículo y versión (`GET /vehicles/{id}/history`, permiso `fleet.audit`), que es otro dato.

## Decisión

Historial es un servicio propio en `services/history`, con base de datos privada `urbanmove_history`, rol propio y migraciones Flyway propias (ADR-17). Sigue la arquitectura hexagonal del ADR-16 y la comprueba con ArchUnit, como Flota.

Construye dos proyecciones de lectura a partir de eventos:

| Proyección | Contenido | Eventos de origen |
| --- | --- | --- |
| Historial de usuario | Alta, reservas y viajes de cada usuario | `UserRegistered` (Usuarios); `VehicleReserved`, `ReservationCancelled`, `ReservationExpired` (Reservas); `RideStarted`, `RideFinished` (Viajes) |
| Historial de vehículo | Reservas, viajes, retiradas, reincorporaciones y traslados de cada vehículo | Los anteriores de Reservas y Viajes; `VehicleWithdrawnForMaintenance`, `VehicleReturnedToService`, `RelocationOrderCreated`, `RelocationOrderCompleted` (Flota); los de Mantenimiento cuando tengan contrato |

Reglas:

- Solo consume eventos. No publica comandos, no modifica otros dominios y no lee sus bases de datos.
- Cada evento se aplica de forma idempotente: el identificador del evento se registra en la misma transacción que la proyección, y una reentrega no duplica filas. Las entradas se ordenan por el instante del hecho, no por el de llegada, para tolerar el desorden.
- Tiene una cola propia por suscripción, con reintentos y DLQ, como el consumidor de Perfiles.
- Expone una API REST de solo lectura con contrato OpenAPI. Un usuario solo consulta su propio historial, según el `sub` del JWT, de forma paginada. El historial de vehículo queda limitado al personal autorizado.
- Los contratos de los eventos consumidos siguen el ADR-13: se aceptan los sobres actuales y los eventos nuevos usan CloudEvents.

La auditoría de cambios de F06 sigue en Flota, como dato propio. Historial no la sustituye ni la lee.

Estado: el primer incremento está en [`services/history`](../../applications/services/history/README.md), con el consumidor de `UserRegistered` y la API del historial propio. También consume los eventos de Reservas, según su contrato; las entradas aparecerán cuando ese servicio los publique. Las de viajes esperan a que Viajes publique los suyos. El historial de vehículo va en un segundo incremento. Usuarios elimina `user_history_events` con la migración V6, sin editar la V4 ya aplicada.

## Alternativas

- **Proyecciones dentro de Usuarios y Flota (decisión anterior del ADR-01).** Incumple el enunciado y mezcla modelos de lectura con los datos transaccionales de esos servicios.
- **Dos servicios, uno por historial.** Duplica despliegue, base y consumidores para el mismo patrón, y el enunciado pide un único Historial.
- **Consultar a Reservas, Viajes y Flota en cada petición.** El historial dependería de la disponibilidad de todos ellos; leer sus bases está prohibido por el ADR-17.
- **Servirlo desde el lago de datos de Analítica.** `curated/` se genera por lotes para análisis, no para consultas por usuario con baja latencia.

## Consecuencias

- El catálogo pasa de 13 a 14 dominios: un módulo más en el reactor, una base más y un servicio más en Compose y en el despliegue.
- Consistencia eventual: un viaje recién terminado puede tardar unos segundos en aparecer.
- El historial empieza con los eventos recibidos tras su despliegue. Los hechos anteriores no se reconstruyen salvo que el productor los vuelva a publicar.
- Reservas, Viajes, Flota y Mantenimiento deben publicar contratos versionados de los eventos que Historial consume.
- El historial de usuario contiene datos personales. Su retención depende del ADR-04, aún propuesto.

## Verificación y seguimiento

Pruebas del primer incremento, ejecutadas en [History CI](../../.github/workflows/history.yml):

- Reglas de ArchUnit.
- Reentrega del mismo evento y llegada fuera de orden.
- Aislamiento entre usuarios.
- Historial vacío.
- Mensaje inválido a la DLQ.
- Integración con PostgreSQL y RabbitMQ reales en el CI.

Revisar esta decisión cuando Reservas y Viajes publiquen sus eventos.
