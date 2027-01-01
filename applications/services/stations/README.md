# Estaciones

[F10 occupancy and evidence API](docs/f10/README.md) implements station-side
holds, departure control and settlement. Fleet integration and a trusted
physical docking source are pending.

## Estado actual

Módulo Maven Java 17 agregado al reactor de 13 dominios. Tiene aplicación Spring Boot, salud Actuator, conexión privada PostgreSQL y migración Flyway en src/main/resources/db/migration.

Compose runs `stations-service` under the `domains` profile on port 8101.
[V2](src/main/resources/db/migration/V2__relocations.sql) adds holds, versions,
observations and durable receipts to the private PostgreSQL database.
Configure JWT_SECRET and JWT_ISSUER consistently with Identity. Without a
verification key the relocation API denies access. Use only the
[fleet_relocation service grant](../users/docs/f10/README.md).

Run `./mvnw -B -ntp -pl services/stations clean verify` from `applications`
(Windows: `.\mvnw.cmd`). For PostgreSQL tests, set STATIONS_TEST_URL to a
dedicated disposable PostgreSQL JDBC URL and set STATIONS_TEST_USER and
STATIONS_TEST_PASSWORD. Flyway migrates this database and tests insert
synthetic records. Without the URL only the HTTP slice runs. PostgreSQL
tests use the real persistence adapter and synthetic station observations.

## Piloto propuesto

Segundo caso de portabilidad tras el [piloto de Flota](../../../docs/plan-implementacion.md#piloto-de-flota).

Un administrador cambia la capacidad, un usuario consulta el resultado y un consumidor de prueba actualiza su proyección. Conservar los UUID y V1. Añadir estado operativo y versión mediante migración incremental. V1 admite capacidad cero, por lo que habrá que revisar los registros existentes antes de endurecer la restricción. Mantener la ocupación entre cero y la capacidad.

| Contrato por acordar | Comportamiento esperado |
| --- | --- |
| `GET /api/v1/estaciones/{id}` | 200 con identificador, capacidad, estado, versión y ETag. 404 si la estación no existe. |
| `PATCH /api/v1/estaciones/{id}` | Exige `estaciones:escribir`, `Idempotency-Key` e `If-Match`. Con capacidad entera positiva y suficiente para la ocupación, devuelve 200 con la nueva versión y ETag. |
| Errores | 401 sin token válido, 403 sin permiso, 409 por reutilizar la clave con otra petición, 412 por versión obsoleta y 422 por capacidad inválida. |
| `urbanmove.estacion.actualizada.v1` | CloudEvents con identificador de estación, capacidad, estado y versión en `data`, según la [propuesta de eventos](../../../docs/eventos.md#entrega-fiable-propuesta). |

Autenticar y autorizar cada intento. Buscar la clave en el ámbito de la identidad, operación y estación. Comparar la petición original, incluida su precondición. Si coincide, devolver el resultado guardado aunque la versión actual haya avanzado. Para una clave nueva, comprobar la versión de forma atómica y persistir cambio, respuesta y evento Outbox en una transacción. Proteger también la unicidad de la clave frente a intentos simultáneos.

Versionar OpenAPI, AsyncAPI y ejemplos válidos e inválidos junto al servicio antes de implementar. El [plan](../../../docs/plan-implementacion.md#piloto-de-estaciones) organiza los incrementos y la [batería de aceptación](../../../docs/pruebas-y-demostracion.md#piloto-de-estaciones) define la evidencia.

Consultar [propiedad de datos](../../../docs/propiedad-datos.md), [despliegue](../../../docs/despliegue.md) y el [registro ADR](../../../docs/adr/README.md).
