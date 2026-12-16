# Flota

Servicio Java 17/Spring Boot, puerto 8103, con PostgreSQL privado y Flyway. La API registra vehículos y garantiza asignación exclusiva y liberación idempotente. El reactor se ejecuta con JDK 21.

## Contrato implementado

Base: `/api/v1/fleet`. El [contrato OpenAPI](src/main/resources/static/openapi.yaml) se sirve también en `/openapi.yaml`.

| Método y ruta | Comportamiento |
| --- | --- |
| `PUT /vehicles/{id}` | Alta con UUID estable y `{"vehicleType":"BICYCLE"}` o `SCOOTER`. 201 al crear; 200 al repetir; 409 si cambia el tipo. Repetir el alta conserva el estado actual. |
| `GET /vehicles/{id}` | Devuelve id, vehicleType, status y version. Estado inicial AVAILABLE; ASSIGNED mientras esté asignado. |
| `PUT /assignments/{operationId}` | Cuerpo `{"vehicleId":"<uuid>"}`. 201 al asignar; 200 al repetir; 409 si está ocupado o el identificador pertenece a otro vehículo. |
| `GET /assignments/{operationId}` | Consulta persistente del resultado: operationId, vehicleId, status ACTIVE/RELEASED y releasedAt. |
| `PUT /assignments/{operationId}/release` | Libera esa asignación; 200 también al repetir. Una liberación antigua nunca libera una asignación posterior. |

UUID o cuerpos inválidos producen 400; recursos ausentes, 404; conflictos de negocio, 409. Fallos transitorios de conexión o bloqueo producen 503 con Retry-After. Los errores usan Problem Details. El alta sirve para aprovisionar datos de desarrollo. Esta entrega no incorpora autorización ni gestión administrativa completa; Compose publica el puerto únicamente en localhost.

El consumidor genera `operationId` antes de enviar la asignación y lo conserva para reintentos y consultas. Tras una respuesta perdida, puede consultar o repetir la misma petición. Si ya fue liberada, recibe RELEASED y no vuelve a adquirir el recurso; una nueva asignación requiere otro identificador. Los errores 404/409 no crean asignaciones y pueden reevaluarse en otra petición.

Cada mutación se confirma en una transacción local. El adaptador JDBC bloquea por operación mediante advisory locks transaccionales y por vehículo mediante `SELECT FOR UPDATE`; el índice parcial de V1 impide dos asignaciones activas. La asignación persistida mantiene la identidad de la operación incluso después de liberarla. El bloqueo entre operaciones del mismo vehículo se resuelve en PostgreSQL, también con varias réplicas del servicio. El dominio y el puerto de aplicación no dependen de Spring ni de PostgreSQL. Otro motor requiere un adaptador con garantías equivalentes.

## Ejecución

Desde la raíz, configurar `.env` conforme a la [guía de despliegue](../../docs/despliegue.md):

```powershell
docker compose --profile domains up -d --build fleet-service
```

Ejemplo PowerShell:

```powershell
$vehicle = [guid]::NewGuid().ToString()
$operation = [guid]::NewGuid().ToString()
$base = 'http://localhost:8103/api/v1/fleet'
Invoke-RestMethod -Method Put -Uri "$base/vehicles/$vehicle" -ContentType 'application/json' -Body '{"vehicleType":"BICYCLE"}'
Invoke-RestMethod -Method Put -Uri "$base/assignments/$operation" -ContentType 'application/json' -Body (@{vehicleId=$vehicle} | ConvertTo-Json)
Invoke-RestMethod -Method Put -Uri "$base/assignments/$operation/release"
```

## Pruebas con PostgreSQL real

La suite borra las tablas del servicio: usar exclusivamente una base desechable. Sin `FLEET_TEST_DB_URL` las pruebas de integración se omiten; el workflow `fleet-ci.yml` proporciona PostgreSQL y las ejecuta en cada PR que afecta al módulo.

```powershell
docker run --name urbanmove-fleet-test --rm -d -e POSTGRES_DB=fleet_test -e POSTGRES_USER=fleet_test -e POSTGRES_PASSWORD=fleet_test -p 127.0.0.1:55439:5432 postgres:17-alpine
# Esperar a que PostgreSQL acepte conexiones.
$env:FLEET_TEST_DB_URL='jdbc:postgresql://localhost:55439/fleet_test'
$env:FLEET_TEST_DB_USER='fleet_test'
$env:FLEET_TEST_DB_PASSWORD='fleet_test'
./services/users/mvnw.cmd -B -pl services/fleet -am verify
docker stop urbanmove-fleet-test
```

La suite verifica contratos HTTP, exclusión concurrente, reintentos idénticos y contradictorios, liberación concurrente y liberaciones antiguas, y rollback ante fallos de escritura al asignar y liberar.

## Integración pendiente

Reservas sigue con respuestas 501 y Viajes conserva su gateway demo. Faltan contratos de coordinación, vinculación con usuario/reserva/viaje, caducidad, recuperación distribuida y publicación de eventos. Esta API acredita exclusión y recuperación local; todavía no valida el ciclo completo de movilidad. ADR-08 y ADR-14 siguen propuestos. Consultar el [registro ADR](../../docs/adr/README.md) y [propiedad de datos](../../docs/propiedad-datos.md).
