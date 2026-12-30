# Flota

Servicio Java 17/Spring Boot, puerto 8103, con PostgreSQL privado y Flyway. La API registra vehículos y garantiza asignación exclusiva y liberación idempotente. El reactor se ejecuta con JDK 21.

## Contrato implementado

## Acceso protegido de F07

El servicio y Compose arrancan en `/api/v2/fleet`. La [especificación protegida](src/main/java/com/urbanmove/fleet/infrastructure/FleetSpec.java) se sirve en `/openapi-v2.json`. Comparte las operaciones y esquemas de [v1](src/main/resources/static/openapi.yaml), añade Bearer, errores 401/403 y `x-scopes` (al menos uno). La versión 2.1.0 incorpora además [alta y consulta de compras por lote](docs/acquisitions.md). Aplicar a las trece operaciones el [contrato de Identidad](../users/docs/contrato-token.md). Usar el mismo `JWT_ISSUER` y `JWT_SECRET` que Identidad, con al menos 32 bytes y una clave distinta por entorno. Nunca registrar credenciales.

- Enviar `Authorization: Bearer <access_token>` también al repetir una petición. La falta de token válido, incluida una audiencia sin `fleet` o un emisor diferente, produce 401. Permisos insuficientes o titular ajeno producen 403.
- Las personas necesitan `fleet.read` para el catálogo y la ficha, además de `fleet.inventory` para ver bajas. Inventario permite altas, edición y baja. `fleet.maintenance` permite retirar y reincorporar. `fleet.audit` permite consultar el historial sin motivos ni actores.
- Reservas usa `fleet.assign` para crear asignaciones y `fleet.release` para liberarlas. Viajes solo recibe `fleet.release`. Cualquiera de esos permisos permite consultar una asignación propia. Flota valida el titular incluso en una repetición. V5 deja sin titular las asignaciones antiguas. Antes del cambio, conciliar las activas con sus propietarios y acreditar su titularidad. Mientras tanto se bloquean las operaciones sobre ellas. La transferencia efectiva y el inicio directo siguen en F11.
- Migrar primero Identidad, renovar las credenciales anteriores y adaptar los clientes. Los ejemplos v1 de esta guía solo se ejecutan en una instancia aislada de pruebas con `FLEET_API_VERSION=v1` y `JWT_ISSUER=urbanmove-local`. Cada instancia sirve una única versión de la API. Nunca conectar la demo anónima a datos reales ni compartir su base con v2. Para v2 sustituir el prefijo y añadir el token correspondiente. MFA y federación quedan fuera de esta fase provisional del ADR-10.

| Método y ruta | Comportamiento |
| --- | --- |
| `PUT /vehicles/{id}` | Alta con UUID estable y `{"vehicleType":"BICYCLE"}` o `SCOOTER`. 201 al crear; 200 al repetir; 409 si cambia el tipo. Repetir el alta conserva el estado actual. |
| `GET /vehicles` | [Catálogo paginado](#catálogo-de-vehículos) con búsqueda por UUID y filtros combinables. |
| `GET /vehicles/{id}` | Devuelve el vehículo, sus metadatos y un ETag fuerte. Permite consultar las bajas por UUID. |
| `GET /vehicles/{id}/history` | [Historial paginado](#historial-y-eventos) en orden de versión. |
| `PATCH /vehicles/{id}` | [Edita metadatos](#edición-y-baja-lógica) y conserva los campos omitidos. |
| `PUT /vehicles/{id}/retirement` | Baja definitiva con motivo obligatorio. |
| `PUT /vehicles/{id}/withdrawals/{workOrderId}` | [Inmovilización](#inmovilización-y-reincorporación) inmediata (200) o diferida (202). |
| `PUT /vehicles/{id}/withdrawals/{workOrderId}/return` | Confirma el cierre apto de la orden vigente y devuelve el vehículo a servicio (200). |
| `PUT /assignments/{operationId}` | Cuerpo `{"vehicleId":"<uuid>"}`. 201 al asignar; 200 al repetir; 409 si está ocupado o el identificador pertenece a otro vehículo. |
| `GET /assignments/{operationId}` | Consulta persistente del resultado: operationId, vehicleId, status ACTIVE/RELEASED y releasedAt. |
| `PUT /assignments/{operationId}/release` | Libera esa asignación; 200 también al repetir. Una liberación antigua nunca libera una asignación posterior. |

UUID o cuerpos inválidos producen 400; recursos ausentes, 404; conflictos de negocio, 409. Fallos transitorios de conexión o bloqueo producen 503 con Retry-After. Los errores usan Problem Details. El alta sirve para aprovisionar datos de desarrollo. Esta entrega no incorpora autorización ni gestión administrativa completa; Compose publica el puerto únicamente en localhost.

El consumidor genera `operationId` antes de enviar la asignación y lo conserva para reintentos y consultas. Tras una respuesta perdida, puede consultar o repetir la misma petición. Si ya fue liberada, recibe RELEASED y no vuelve a adquirir el recurso; una nueva asignación requiere otro identificador. Los errores 404/409 no crean asignaciones y pueden reevaluarse en otra petición.

Cada mutación se confirma en una transacción local. El adaptador JDBC bloquea por operación mediante advisory locks transaccionales y por vehículo mediante `SELECT FOR UPDATE`; el índice parcial de V1 impide dos asignaciones activas. La asignación persistida mantiene la identidad de la operación incluso después de liberarla. El bloqueo entre operaciones del mismo vehículo se resuelve en PostgreSQL, también con varias réplicas del servicio. El dominio y el puerto de aplicación no dependen de Spring ni de PostgreSQL. Otro motor requiere un adaptador con garantías equivalentes.

## Edición y baja lógica

Leer el vehículo por UUID y guardar el `ETag` completo, incluidas las comillas. Cada escritura exige ese valor en `If-Match` y un UUID nuevo en `Idempotency-Key`. Ejemplo en PowerShell para una bicicleta disponible de una base de pruebas. Sustituir el UUID por uno del catálogo.

```powershell
$uri = 'http://localhost:8103/api/v1/fleet/vehicles/00000000-0000-4000-8000-000000000001'
$current = Invoke-WebRequest -Uri $uri
$headers = @{ 'If-Match' = [string]$current.Headers.ETag; 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$patch = '{"model":"Urbana 2","manufacturer":"Acme","purchaseDate":"2024-01-15"}'
$updated = Invoke-WebRequest -Method Patch -Uri $uri -Headers $headers -ContentType application/json -Body $patch
$updated.Content
```

Para dar de baja el vehículo, enviar `PUT` a la misma URL con sufijo `/retirement`, el ETag actualizado, otra clave y un cuerpo como `{"reason":"Daño estructural"}`. **La baja es irreversible.** El catálogo excluye ese UUID. Repetir el alta original devuelve el estado actual sin reactivarlo y una nueva asignación falla con 409.

- Se puede editar un activo `AVAILABLE` o `WITHDRAWN`. Enviar al menos un campo. Modelo y fabricante admiten hasta 120 caracteres y el motivo hasta 500. Se recortan espacios exteriores. La fecha es ISO de calendario y no puede superar el día UTC actual. Un cambio efectivo incrementa la versión una vez. Una edición idéntica conserva el ETag.
- Ante una respuesta perdida, repetir la acción con la misma clave, precondición y cuerpo equivalente. PostgreSQL conserva el resultado original y su versión, incluso si después hubo otra edición. Consultar el GET para leer el estado más reciente.
- La falta de `If-Match` produce 428. Un formato incorrecto, clave ausente, nulos, campos ajenos o inmutables producen 400. Texto vacío o demasiado largo y fecha futura producen 422. Una versión obsoleta produce 412. Una clave reutilizada con otra intención o una transición incompatible producen 409.
- La baja exige ausencia de asignación, traslado e intervención abiertos. Desde `WITHDRAWN` se exige además `workOrderId` y cierre técnico para baja de esa misma orden. La migración [V2](src/main/resources/db/migration/V2__inventory.sql) añade estas referencias locales. F05 mantiene la orden vigente. La comunicación del dictamen de baja desde Mantenimiento y los traslados de F10 siguen pendientes. El cliente de inventario no puede certificar el cierre.
- El adaptador usa la identidad del servidor si existe y, en el piloto sin autenticación, comparte el ámbito `local`. Reservar ese ámbito para la demo aislada. El motivo se guarda en Flota y queda fuera de las respuestas públicas.

## Inmovilización y reincorporación

Usar la misma precondición `If-Match` y una clave UUID `Idempotency-Key` por intención, como en F03. Enviar el identificador de la orden de Mantenimiento en la ruta y un motivo de 1 a 500 caracteres en el cuerpo. Por ejemplo, con `$uri` apuntando a un vehículo de prueba como en la sección anterior y `$workOrderId` al UUID de una orden nueva:

```powershell
$withdrawal = "$uri/withdrawals/$workOrderId"
$current = Invoke-WebRequest -Uri $uri
$headers = @{ 'If-Match' = [string]$current.Headers.ETag; 'Idempotency-Key' = [guid]::NewGuid().ToString() }
Invoke-WebRequest -Method Put -Uri $withdrawal -Headers $headers -ContentType application/json -Body '{"reason":"Revisar frenos"}'
```

| Estado al recibir la orden | Resultado |
| --- | --- |
| `AVAILABLE` | 200 con `WITHDRAWN`. Las nuevas asignaciones fallan con 409. |
| `ASSIGNED` | 202 con `pendingWithdrawal=true`. La asignación sigue activa. Al liberarla, Flota pasa directamente a `WITHDRAWN` y desactiva el indicador en la misma transacción. |
| Orden vigente, traslado, baja definitiva u orden reutilizada con otra clave | 409 sin modificar el activo si la versión coincide. |

Un reintento idéntico recupera código, cuerpo y ETag originales, incluso un 202 tras la liberación. Consultar el vehículo para leer su estado actual. Si la liberación ganó la carrera y se recibe 412, volver a leer el activo y confirmar la retirada con el nuevo ETag. Una petición rechazada no consume la clave.

Solo al confirmar que la intervención ha terminado y el activo está apto, enviar `PUT` a `$withdrawal/return` sin cuerpo, con el último ETag y una nueva clave. Se exige `WITHDRAWN`, la orden vigente, ausencia de asignación o traslado y que no exista dictamen de baja. Se conserva la referencia histórica para impedir reutilizaciones, incluso en otro vehículo.

La migración [V3](src/main/resources/db/migration/V3__withdrawals.sql) reserva las órdenes conocidas en V2. Si hay una misma orden vinculada a varios activos, reconciliar antes de migrar. Antes de aceptar retiradas diferidas, sustituir todas las réplicas antiguas que liberan siempre a `AVAILABLE`. El piloto registra el actor local y el motivo en Flota. F07 protege estas operaciones en v2. La integración con Mantenimiento y el bloqueo de inicio en los consumidores reales corresponden a F11.

## Catálogo de vehículos

`GET /api/v1/fleet/vehicles` devuelve 200 con `items` y `nextCursor`. Cada elemento tiene la misma forma que la consulta individual. Si no hay coincidencias, devuelve `{"items":[],"nextCursor":null}`. La consulta directa por ruta sigue devolviendo 404 para un UUID inexistente.

| Parámetro opcional | Uso |
| --- | --- |
| `id` | UUID completo con guiones. Coincidencia exacta. |
| `vehicleType` | `BICYCLE` o `SCOOTER`. |
| `status` | `AVAILABLE`, `ASSIGNED` o `WITHDRAWN`. La retirada diferida sigue figurando como `ASSIGNED` con `pendingWithdrawal=true`. |
| `limit` | Entero de 1 a 100. Por defecto, 25. |
| `cursor` | Valor opaco de la respuesta anterior. Repetir los mismos filtros. El tamaño de página puede variar. |

Los filtros se aplican conjuntamente. Las bajas `RETIRED` se excluyen incluso al buscar por UUID. Se rechazan con 400 las consultas con parámetros desconocidos, repetidos o inválidos y los cursores que no corresponden a los filtros.

Ejemplo en PowerShell con el servicio local iniciado y bicicletas disponibles en la base de desarrollo.

```powershell
$catalogo = 'http://localhost:8103/api/v1/fleet/vehicles'
$filtros = 'vehicleType=BICYCLE&status=AVAILABLE&limit=2'
$pagina = Invoke-RestMethod -Uri "${catalogo}?${filtros}"
$pagina.items
if ($pagina.nextCursor) {
    $siguiente = Invoke-RestMethod -Uri "${catalogo}?${filtros}&cursor=$($pagina.nextCursor)"
    $siguiente.items
}
```

El orden es ascendente por UUID de PostgreSQL. Cada página comienza después del último UUID entregado. El cursor es nulo al terminar, incluso cuando la última página está llena. Con datos estables se recorre el conjunto una sola vez. Las escrituras concurrentes pueden cambiar las coincidencias entre peticiones. Solo una asignación confirmada garantiza exclusividad.

## Ejecución

Desde la raíz, configurar `.env` conforme a la [guía de despliegue](../../../docs/despliegue.md):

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

## Arquitectura y pruebas del núcleo

El controlador usa [FleetOperations](src/main/java/com/urbanmove/fleet/application/FleetOperations.java). [FleetService](src/main/java/com/urbanmove/fleet/application/FleetService.java) coordina las once operaciones y delimita cada escritura atómica mediante el puerto [FleetStore](src/main/java/com/urbanmove/fleet/application/FleetStore.java). El [dominio](src/main/java/com/urbanmove/fleet/domain/Fleet.java) valida identidad, tipo y transiciones. [JdbcFleetStore](src/main/java/com/urbanmove/fleet/infrastructure/JdbcFleetStore.java) aplica la transacción, toma los bloqueos en orden de operación y vehículo y obtiene de PostgreSQL el instante de liberación.

Para ejecutar solo las pruebas unitarias y de arquitectura sin servicios externos desde `applications/` con JDK 21 en PowerShell, usar `./mvnw.cmd -B -pl services/fleet "-Dtest=VehicleTest,FleetServiceTest,CatalogQueryTest,FleetArchitectureTest" clean test`. La compilación limpia elimina clases obsoletas de la versión anterior del adaptador. El control negativo de ArchUnit importa expresamente una clase de prueba con una dependencia SQL prohibida. Las reglas ordinarias analizan únicamente clases de producción.

## Historial y eventos

`GET /api/v1/fleet/vehicles/{id}/history?limit=25` devuelve `items` en versión ascendente y `nextCursor`. Enviar el valor como `cursor` para continuar hasta obtener `null`. El límite admite de 1 a 100 y por defecto vale 25. Una consulta inválida o un cursor de otro vehículo devuelve 400. Un vehículo desconocido devuelve 404. La respuesta muestra instante, operación, versión, estados anterior y resultante y retirada pendiente. El actor y el motivo se conservan internamente y quedan fuera de la respuesta y del evento. En v2 se exige `fleet.audit`.

[Flyway V4](src/main/resources/db/migration/V4__history_outbox.sql) guarda una fila `BASELINE` por activo previo con su versión actual y la hora de migración, sin reconstruir cambios ni emitir altas ficticias. Cada cambio posterior confirma en PostgreSQL el estado, el resultado idempotente cuando procede, `vehicle_history` y `fleet_outbox` en una transacción. Las repeticiones sin cambio conservan la versión. El piloto conserva los registros sin purga automática.

[AsyncAPI 1.0.0](src/main/resources/static/asyncapi.yaml) recoge los ocho tipos y un ejemplo. El [JSON Schema](src/main/resources/static/vehicle.v1.schema.json) valida CloudEvents 1.0 en formato estructurado. La clave de enrutamiento del intercambio de tipo topic `fleet.events` coincide con `type`. Los mensajes son persistentes. Se garantiza entrega al menos una vez bajo recuperación del broker y de la ruta. Puede haber duplicados y desorden.

- Fuera de Compose, activar `FLEET_EVENTS_ENABLED=true` y configurar `SPRING_RABBITMQ_HOST`, `SPRING_RABBITMQ_PORT`, `SPRING_RABBITMQ_USERNAME` y `SPRING_RABBITMQ_PASSWORD`. Con el envío desactivado se siguen guardando pendientes.
- El publicador procesa hasta 50 mensajes por ciclo con un segundo entre ciclos. Reserva cada fila durante 30 segundos y publica fuera de la transacción. Solo marca `sent_at` tras confirmación positiva en cinco segundos y sin devolución por falta de ruta. Ante fallo reintenta con espera exponencial aleatoria de hasta 60 segundos y el mismo identificador. Para ver el retraso consultar `SELECT count(*), min(created_at) FROM fleet_outbox WHERE sent_at IS NULL`.
- Compose habilita `FLEET_EVENTS_PILOT_QUEUE=true` para inspeccionar `fleet.pilot` y `fleet.pilot.dlq`. Por defecto la cola acumula mensajes para inspección. El [consumidor opcional](#operación-de-f08) los retira al confirmar su recepción. Antes de producir para otros servicios, declarar sus colas duraderas con `urbanmove.fleet.*.v1` y retirar la suscripción piloto. Para las compras, vincular además la clave específica del [contrato F09](docs/acquisitions.md#persistencia-y-eventos). Una confirmación del broker acredita enrutamiento a alguna cola, sin acreditar el procesamiento por todos los consumidores.
- El [consumidor de prueba](src/test/java/com/urbanmove/fleet/PilotConsumer.java) confirma después de guardar juntos el par `(source,id)` y la proyección. Ignora versiones antiguas y consulta el vehículo por HTTP ante saltos. El ensayo rechaza mensajes inválidos a la DLQ. Para reprocesar, corregir la causa, recuperar el evento original validado, conservar su identidad y comprobar el efecto antes de retirar la copia de cuarentena.

## Caída de RabbitMQ

El [ensayo CH-FLT-01](../../../automations/integration/README.md#ch-flt-01) comprueba con Docker local que una edición sobrevive al corte del broker y se entrega tras su recuperación. [Resultados y límites](../../../docs/pruebas-y-demostracion.md#ch-flt-01).

## Operación de F08

- `/actuator/health/readiness` incluye PostgreSQL. La caída de RabbitMQ retrasa entregas, mientras el Outbox permite seguir aceptando escrituras. La sonda de vida no depende del broker.
- Cada petición recibe `X-Correlation-Id`. La migración V6 conserva ese UUID en `fleet_outbox.request_id` y usa el identificador de evento para las filas previas. Los registros `fleet.committed` y `fleet.confirmed` contienen el identificador de petición y el de evento. El consumidor recibe el primero como propiedad AMQP `correlation_id` y el segundo como `message_id`. El campo CloudEvents `correlationid` sigue identificando la operación de negocio.
- Micrometer registra `http.server.requests` por resultado HTTP, incluidos conflictos 409, `fleet.transaction`, `fleet.lock` por clase de bloqueo y `fleet.outbox.failures`. No añadir identificadores como etiquetas. Por defecto se exponen únicamente salud e información. Para inspección aislada habilitar `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,info,metrics` y consultar `/actuator/metrics/{nombre}`. No exponer ese puerto a clientes.
- Con el publicador activo se muestrean `fleet.outbox.pending` y `fleet.outbox.oldest.seconds`. `fleet.outbox.alert` se activa si hay pendientes y el más antiguo alcanza `FLEET_ALERT_SECONDS` (60 por defecto, 1 en caos). Revisar disponibilidad del broker, rutas y confirmaciones antes de reintentar manualmente. El publicador reintenta automáticamente.
- El contador Micrometer `fleet.pilot.duplicates` suma una unidad por cada entrega válida adicional con el mismo par CloudEvents `(source,id)` tras confirmar la transacción. No usa etiquetas ni cuenta fallos de publicación, mensajes inválidos o versiones atrasadas con identidad distinta. Es acumulativo por proceso. Para varias réplicas, sumar los incrementos de cada una.
- En un entorno de prueba aislado, activar `FLEET_EVENTS_ENABLED=true`, `FLEET_EVENTS_PILOT_QUEUE=true` y `FLEET_PILOT_CONSUMER=true` para consultar `/actuator/metrics/fleet.pilot.duplicates` con las métricas habilitadas. Este consumidor confirma y retira mensajes de `fleet.pilot`. No activarlo durante la inspección manual ni CH-FLT-01. Por defecto está apagado. V7 conserva solo las identidades recibidas en PostgreSQL, sin purga automática. Tras reiniciar, el contador vuelve a cero y se mantienen las identidades. Los mensajes inválidos van a la DLQ.
- Con cola piloto se añaden `fleet.pilot.dlq`, con −1 para lectura no disponible, y `fleet.pilot.alert`, activa si hay mensajes en cuarentena. Revisar el esquema y el consumidor antes del reproceso. Las transiciones de alarma y recuperación generan un registro `fleet.alert`. No se envían avisos externos.
- [CH-FLT-02](../../../automations/integration/README.md#ch-flt-02) comprueba aislamiento y recuperación tras la pérdida de una réplica. [Guía de evidencias](../../../docs/pruebas-y-demostracion.md#ch-flt-02).

## Compatibilidad de contratos

[Ejecutar el control de F08](../../../automations/integration/README.md#compatibilidad-de-flota) antes de proponer cambios en OpenAPI, AsyncAPI o el esquema de eventos. Fleet CI compara los contratos con la revisión de referencia antes de ejecutar Maven. Las pruebas de ArchUnit siguen comprobando los límites del núcleo.

## Pruebas con PostgreSQL real

La suite borra las tablas del servicio: usar exclusivamente una base desechable. Sin `FLEET_TEST_DB_URL` las pruebas de integración se omiten. Ejecutar los comandos desde `applications/`; el workflow `fleet-ci.yml` proporciona PostgreSQL y RabbitMQ y las ejecuta en cada PR que afecta al módulo.

```powershell
docker run --name urbanmove-fleet-test --rm -d -e POSTGRES_DB=fleet_test -e POSTGRES_USER=fleet_test -e POSTGRES_PASSWORD=fleet_test -p 127.0.0.1:55439:5432 postgres:17-alpine
# Esperar a que PostgreSQL acepte conexiones.
$env:FLEET_TEST_DB_URL='jdbc:postgresql://localhost:55439/fleet_test'
$env:FLEET_TEST_DB_USER='fleet_test'
$env:FLEET_TEST_DB_PASSWORD='fleet_test'
docker run --name urbanmove-fleet-mq-test --rm -d -e RABBITMQ_DEFAULT_USER=fleet_test -e RABBITMQ_DEFAULT_PASS=fleet_test -p 127.0.0.1:55672:5672 rabbitmq:4-management-alpine
# Esperar a que rabbitmq-diagnostics -q check_running termine correctamente dentro del contenedor.
$env:RUN_FLEET_RABBIT_TESTS='true'
$env:SPRING_RABBITMQ_HOST='127.0.0.1'
$env:SPRING_RABBITMQ_PORT='55672'
$env:SPRING_RABBITMQ_USERNAME='fleet_test'
$env:SPRING_RABBITMQ_PASSWORD='fleet_test'
./mvnw.cmd -B -pl services/fleet -am clean verify
docker stop urbanmove-fleet-mq-test
docker stop urbanmove-fleet-test
```

La suite verifica contratos HTTP, exclusión concurrente, reintentos idénticos y contradictorios, liberación concurrente y liberaciones antiguas, y rollback ante fallos de escritura al asignar y liberar.

## Criterios de cierre de Flota

La [especificación funcional y técnica de fase 1](docs/especificacion.md) detalla contratos futuros, modelo de persistencia, permisos, eventos, integración y [aplicación de los ADR](docs/especificacion.md#aplicación-de-los-adr).

El [plan](../../../docs/plan-implementacion.md#piloto-de-flota) prioriza este servicio como primer piloto. El contrato anterior describe la API actual. Las tablas distinguen el núcleo verificado de las ampliaciones pendientes según ADR-13, ADR-14 y ADR-16. Cada fila necesita una prueba reproducible y evidencia asociada a una revisión.

### Núcleo funcional

| ID | Capacidad y punto de partida | Criterio de aceptación |
| --- | --- | --- |
| F01 | Alta y consulta individual implementadas | Mantener los cinco contratos originales. Repetir un alta con el mismo UUID y tipo conserva versión, estado y asignación. Cambiar el tipo devuelve 409. Validar 400 y 404 según OpenAPI. |
| F02 | Catálogo implementado | Buscar por UUID, filtrar por tipo y estado y combinar filtros. Con datos estables, recorrer páginas con orden determinista y desempate por UUID sin duplicar ni perder activos. Un filtro válido sin resultados devuelve una colección vacía. Rechazar límites inválidos. |
| F03 | Edición y baja lógica implementadas | Editar modelo, fabricante y fecha de compra con versión esperada. Mantener UUID y tipo inmutables. Dos ediciones distintas sobre la misma versión producen una sola escritura. La baja conserva historial, excluye del catálogo disponible e impide nuevas asignaciones y reactivación por alta repetida. |
| F04 | Asignación y liberación implementadas | Con dos solicitantes y un vehículo disponible, solo uno obtiene la asignación y el otro recibe 409. Una clave reutilizada para otro vehículo falla. Tras perder la respuesta y reiniciar, consultar o repetir recupera el resultado. Una liberación antigua nunca afecta a la nueva asignación. |
| F05 | Inmovilización y reincorporación implementadas en Flota | Aplicar las [transiciones de Flota](../../../docs/estados.md#transiciones-de-flota). Conservar motivo, referencia de intervención y autor. Probar competición entre asignación, retirada y baja. Solo una operación incompatible puede ganar. Repetir una orden antigua nunca anula otra posterior. |
| F06 | [Historial y eventos](#historial-y-eventos) implementados en el piloto | Registrar por vehículo operación, instante, actor autorizado, versión y cambio. Persistir cambio, resultado idempotente y evento Outbox en una transacción. Un fallo revierte todo. Un reintento sin cambio no avanza versión ni genera eventos adicionales. Publicar altas, modificaciones, asignaciones, liberaciones, retiradas, reincorporaciones y bajas con esquema versionado. |
| F07 | [Acceso protegido v2](#acceso-protegido-de-f07) implementado | Separar permisos de consulta, gestión de inventario, asignación por servicios e intervención técnica. Autenticar y autorizar también las repeticiones. Probar cada permiso concedido y denegado, 401 sin token válido y 403 sin autorización, sin efectos ni exposición de resultados ajenos. |
| F08 | [Control de compatibilidad](#compatibilidad-de-contratos), [operación](#operación-de-f08) y [recuperación verificada en Docker y GitHub Actions](../../../docs/pruebas-y-demostracion.md#cierre-de-f08) | Actualizar OpenAPI y publicar AsyncAPI con ejemplos válidos e inválidos. Detectar cambios incompatibles en CI. Verificar límites del núcleo, migraciones incrementales desde V1 con asignaciones activas, aislamiento de credenciales, salud, métricas y trazas correlacionadas. Superar los casos locales 1 a 4 de la [batería de fallos](../../../docs/pruebas-y-demostracion.md#piloto-de-flota). |

El núcleo F01–F08 está cerrado en Docker con PostgreSQL, RabbitMQ, autorización v2 y un consumidor piloto. La portabilidad requiere ejecutar los cinco casos en ambos destinos.

### Dominio completo

Además del núcleo se exigen estos resultados del ámbito asignado por [ADR-01](../../../docs/adr/ADR-01-microservicios-y-contenerizacion-portable.md). Las fichas históricas de inventario, disponibilidad y recolocación siguen siendo referencias de migración dentro de Flota.

| ID | Capacidad | Criterio de aceptación |
| --- | --- | --- |
| F09 | [Adquisiciones implementadas en v2](docs/acquisitions.md) | Registrar lote, proveedor, costes y vehículos incorporados. Repetir la compra no duplica activos, costes ni eventos. Un lote rechazado no deja altas parciales. Reconciliar inventario e historial con el lote original. |
| F10 | Recolocación | Recibir una propuesta de demanda identificable, aceptarla o rechazarla y seguir la orden por origen, destino y responsable hasta cierre o cancelación. Evitar traslados simultáneos del mismo vehículo y su asignación durante el traslado. Repetir la propuesta o su cierre produce un único efecto. |
| F11 | Coordinación e historial distribuido | Con servicios reales, verificar reserva, caducidad, cancelación, inicio y fin de viaje, compensación y recuperación tras caída. Conciliar retirada y vuelta al servicio con Mantenimiento y las señales de Telemetría. Contrastar destino y capacidad con Geolocalización y Estaciones por contrato. Reconstruir el historial por vehículo sin duplicados ni lecturas de bases ajenas. |

Flota se considera terminada cuando F01–F11 cuentan con evidencia satisfactoria, los contratos ampliados se han vuelto a verificar en ambos destinos y se ha demostrado la portabilidad del servicio. Una simulación de otro dominio solo acredita el contrato local. Los procedimientos de producción y la aceptación global de infraestructura se siguen por separado en E6/E7.

## Integración pendiente

Reservas sigue con respuestas 501 y Viajes conserva su gateway demo. Faltan contratos de coordinación, vinculación con usuario/reserva/viaje, caducidad, recuperación distribuida y consumidores reales. Esta API acredita exclusión y recuperación local; todavía no valida el ciclo completo de movilidad. ADR-14 fija los ciclos y ADR-08 sigue propuesto. Consultar el [registro ADR](../../../docs/adr/README.md) y [propiedad de datos](../../../docs/propiedad-datos.md).

## F11 contract proposal

The [assignment handoff contract](docs/f11/README.md) defines preparation, transfer, recovery and a complete proposed Fleet v3 contract and coordinated single-version cutover. The [implementation](docs/f11/implementation.md) includes domain decisions, PostgreSQL persistence and transactional Outbox delivery. The v3 HTTP endpoints and distributed integration remain pending. The current v2 API and its runtime specification are unchanged.
