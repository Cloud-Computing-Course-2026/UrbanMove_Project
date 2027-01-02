# Flota · Especificación funcional y técnica

**Estado a 28 de diciembre de 2026.** El [núcleo F01–F08](../README.md#núcleo-funcional) está verificado en Docker y CI. La [API protegida v2](../README.md#acceso-protegido-de-f07) ofrece trece operaciones. Conserva las once originales de [OpenAPI 1.4.0](../src/main/resources/static/openapi.yaml) y añade el registro y la consulta de [compras por lote de F09](acquisitions.md).

El [plan del piloto](../../../../docs/plan-implementacion.md#piloto-de-flota) separa las pruebas de portabilidad de las ampliaciones del servicio. Quedan pendientes F10, F11 y la integración con los consumidores reales. Cada incremento requiere actualizar los contratos ejecutables y las pruebas de compatibilidad.

## Alcance y autoridad

Flota decide si un activo se puede asignar. Un listado es una instantánea informativa. Solo el éxito de la asignación autoriza al solicitante a contar con el vehículo. Un usuario reserva a través de Reservas. El técnico actúa por medio de Mantenimiento. Administración usa las mismas API autorizadas que cualquier otro cliente.

| Participante | Responsabilidad e intercambio con Flota |
| --- | --- |
| Reservas | Persiste un UUID de operación antes de solicitar el vehículo. Conserva plazo y ciclo de reserva. Solicita liberación por cancelación, caducidad o compensación. |
| Viajes | Recibe la referencia de asignación al consumir la reserva. Conserva viaje y tarifa. Tras confirmar cierre físico, pide liberar la operación vigente. |
| Mantenimiento y Telemetría | Telemetría aporta señales. Mantenimiento abre y cierra órdenes. Flota registra el efecto de la orden sobre la disponibilidad. |
| Estaciones y Geolocalización | Validan capacidad, destino y posición por contratos propios. Ningún recuento derivado autoriza una asignación. |
| Analítica | Consume eventos o exportaciones. Su proyección de demanda alimenta las propuestas de recolocación. Flota decide y registra su ejecución. |

F01–F08 forman el núcleo. F09 amplía el inventario con adquisiciones. F10 cubre la recolocación y F11 la coordinación distribuida. Durante las pruebas locales se admiten consumidores y clientes de prueba identificados como tales. El cierre distribuido exige los propietarios reales.

## Contrato HTTP y ampliaciones previstas

La base protegida es `/api/v3/fleet`. Los identificadores de vehículo, asignación e intervención son UUID. Se mantiene `BICYCLE` o `SCOOTER`. El adaptador de un consumidor antiguo traduce `BIKE` a `BICYCLE`. Un identificador numérico de reserva se guarda como referencia externa con su origen, nunca se convierte en el UUID de operación.

Conservar las respuestas actuales de alta, consulta, asignación y liberación, incluida la devolución del estado **actual** al repetir una operación conocida. Los campos nuevos serán opcionales para clientes existentes. La autenticación obligatoria cambia el acceso. La [versión mayor 2](../README.md#acceso-protegido-de-f07) exige tokens en todas las operaciones. Migrar los clientes antes de activarla. Si un consumidor no admite los estados ampliados o el nuevo contrato, introducir una versión mayor y acordar la retirada de la anterior antes del despliegue. Ninguna versión anónima se expondrá en AWS.

| Caso | Operación adicional | Entrada y resultado |
| --- | --- | --- |
| F02 implementado | `GET /vehicles` | Filtros opcionales `id`, `vehicleType`, `status`, combinados por intersección. 200 con `items` y `nextCursor` nulo al terminar. |
| F03 implementado | `PATCH /vehicles/{id}` | Uno o más de `model`, `manufacturer`, `purchaseDate`. 200 con el activo y su ETag. Omitir conserva el valor. |
| F03 implementado | `PUT /vehicles/{id}/retirement` | `reason` obligatorio. En un activo retirado exigir además `workOrderId` vigente con cierre técnico para baja ya confirmado. 200 con el activo dado de baja. Se conserva la consulta por UUID. |
| F05 implementado | `PUT /vehicles/{id}/withdrawals/{workOrderId}` | `reason` obligatorio. 200 con retirada efectiva o 202 con `pendingWithdrawal=true` si hay asignación activa. |
| F05 implementado | `PUT /vehicles/{id}/withdrawals/{workOrderId}/return` | La petición sin cuerpo confirma cierre y aptitud para servicio. 200 con el activo reincorporado. |
| F06 implementado | `GET /vehicles/{id}/history` | 200 con cambios por versión ascendente y paginación por cursor. Devuelve instante UTC, operación, versión y transición. Restringir actor y motivo a auditoría. |
| F09 implementado | `PUT /purchases/{batchId}` | Requiere `fleet.purchase`. Devuelve 201 al registrar el lote, 200 al repetirlo y 409 si cambia el contenido o ya existe un activo. |
| F09 implementado | `GET /purchases/{batchId}` | Requiere `fleet.purchase`. Devuelve el recibo original con el coste total o 404 si el lote no existe. |

**Consulta F02.** El [catálogo](../README.md#catálogo-de-vehículos) busca por UUID exacto. El puerto de aplicación solicita una fila adicional para determinar si existe otra página. JDBC aplica filtros parametrizados, frontera exclusiva y límite en la consulta sobre la clave primaria de activos. El adaptador HTTP codifica el último UUID y una suma de comprobación ligada a los filtros y al orden. El cursor no otorga permisos ni representa una instantánea persistente.

Las bajas están excluidas del catálogo. La consulta administrativa explícita de `RETIRED` requiere F03 y autorización de inventario de F07. Hasta entonces el filtro se rechaza con 400.

**Validación.** En altas existentes se conserva el cuerpo de v1. Para las nuevas operaciones, rechazar campos desconocidos, nulos, texto vacío, cambios de identidad, tipo, versión o estado directo. Límite de 120 caracteres como máximo para modelo y fabricante y 500 para motivo. Fecha de compra en formato AAAA-MM-DD, hasta el día actual UTC. Permitir edición de metadatos de activos disponibles o retirados temporalmente. Un cambio sin diferencias responde 200 sin crear otra versión.

### Concurrencia y reintentos

- Devolver en lectura individual un ETag fuerte derivado del UUID y la versión. Las nuevas escrituras HTTP sobre un activo existente requieren `If-Match` e `Idempotency-Key` UUID. Un alta nueva parte de versión 0. Cada cambio efectivo incrementa la versión una sola vez. Las transiciones permitidas se mantienen en [Estados](../../../../docs/estados.md#transiciones-de-flota).
- Autenticar y comprobar permisos y alcance en cada intento. Para las nuevas escrituras, serializar la clave por identidad interna y comparar método, ruta, cuerpo normalizado y precondición. Si coincide, devolver código, cuerpo y ETag originales **antes** de comprobar la versión actual. Si difiere, responder 409. Para conocer el estado posterior a un 202 consultar el vehículo. Una clave nueva comprueba la versión bajo bloqueo. Guardar éxitos en la misma transacción y permitir corregir solicitudes rechazadas.
- F01 y F04 conservan sus identificadores naturales y las reglas de v1. La operación liberada sigue en `RELEASED` aunque se repita su asignación. Consultar el mismo UUID tras una respuesta perdida. Nunca generar otro UUID para reintentar un resultado ambiguo.
- Una orden técnica ya procesada no puede reabrirse con una clave nueva. Rechazar una segunda orden incompatible mientras exista otra vigente. La referencia cerrada no puede reincorporar un vehículo retirado de nuevo. Una baja es definitiva. Si el dictamen técnico es de baja, Mantenimiento comunica el cierre mediante el hecho `WorkOrderClosed` con UUID de orden, activo, versión y resultado. Flota valida el origen, deduplica y registra el cierre sin reincorporar. Hasta entonces rechaza la baja por conflicto. Si el dictamen es de aptitud, la orden de reincorporación confirma el cierre en la misma escritura.

| Respuesta | Tratamiento esperado |
| --- | --- |
| 400 / 422 | 400 por formato, campos obligatorios, filtros o cursor inválidos. 422 por reglas de contenido de los campos nuevos, como una fecha futura. |
| 401 / 403 | Token ausente o inválido / identidad válida sin permiso o alcance. Comprobar antes de informar sobre la existencia del activo. |
| 404 / 409 | Recurso ausente / conflicto de negocio, orden, clave o transición. Leer el estado antes de decidir otra acción. |
| 428 / 412 | Falta la precondición exigida / versión obsoleta. Leer de nuevo y confirmar la intención antes de enviar una escritura distinta. |
| 503 | Fallo transitorio de persistencia o bloqueo. Respetar `Retry-After` y recuperar por la misma clave. |

Usar `application/problem+json` con código estable y correlación, sin datos internos. En F03, una bicicleta disponible en versión 0 se edita con permiso, ETag de lectura y clave nueva. Cambiar el modelo a «Urbana 2» devuelve 200 y versión 1. Repetir idéntico devuelve ese resultado. Otra clave con el ETag inicial devuelve 412. Cambiar el modelo reutilizando la primera clave devuelve 409. Solo queda un cambio de modelo.

## Permisos propuestos

F07 aplica el [contrato de tokens](../../users/docs/contrato-token.md) en v2. ADMIN recibe `fleet.purchase` para compras. Identity 1.3.0 issues `fleet.relocate` to ADMIN. Fleet 3.4.0 requires ADMIN and this scope to read and decide proposals and read orders. Only the relocation_proposal client with fleet.relocation.propose can submit them. Only the responsible ADMIN with fleet.relocate can issue movement commands.

Aplicar la [política de identidad](../../../../docs/seguridad-limpieza.md). Validar tokens de acceso, firma, vigencia, emisor y audiencia del servicio. Traducir permisos externos a capacidades internas y denegar por defecto. Identificar servicios por identidad de carga y personas por identidad interna. El MFA administrativo corresponde a la fase federada pendiente del ADR-10.

| Permiso interno | Actor previsto y alcance |
| --- | --- |
| `fleet.read` | Clientes autorizados del catálogo. Solo información operativa sin costes, actor ni motivo. |
| `fleet.inventory` | Gestión de inventario. Alta, edición, baja y consulta de bajas. |
| `fleet.assign` | Reservas. Crear y consultar asignaciones propias. |
| `fleet.release` | Reservas o Viajes según titular de la operación. Consultar y liberar solo la asignación vinculada. |
| `fleet.maintenance` | Mantenimiento. Retirar, comunicar cierre y reincorporar con orden verificable. |
| `fleet.audit` | Personal autorizado a consultar el historial. La API sigue excluyendo los motivos. |
| `fleet.purchase` / `fleet.relocate` | Gestión de compras / coordinación logística. Separar la propuesta automática de la autorización para ejecutar traslados. |

El piloto usa una identidad de prueba con permisos explícitos de asignación y liberación. Antes de activar la autorización sobre datos históricos, reconciliar las asignaciones sin titular. Bloquear su manipulación ordinaria hasta acreditar la vinculación. Registrar las excepciones operativas con autorización y trazabilidad.

## Persistencia y componentes

El módulo conserva Java 17 y el reactor requiere JDK 21. Las trece operaciones de v2 tienen [núcleo y adaptador separados](../README.md#arquitectura-y-pruebas-del-núcleo). El puerto de salida cubre lectura, escritura, bloqueos y ejecución transaccional. Las pruebas de ArchUnit verifican que dominio y aplicación se mantienen independientes de Spring, JDBC y SDK cloud. VehicleHistory permite leer cambios. FleetStore registra los cambios y Outbox gestiona la entrega fuera de la transacción.

Ampliar exclusivamente PostgreSQL `urbanmove_fleet` mediante migraciones Flyway posteriores a V1. Los nombres siguientes son lógicos. Conservar UUID, versiones, resultados previos, índice único parcial de asignaciones activas y unicidad de `operation_id`.

| Datos | Invariantes y migración |
| --- | --- |
| Activos | Añadir metadatos inicialmente opcionales, baja e intervención pendiente. Indexar consultas por tipo, estado y UUID según planes de ejecución. No inventar fechas de compra para activos previos. |
| Asignaciones e intervenciones | Vincular titular, referencia externa y orden vigente al vehículo. Una asignación activa y como máximo una retirada pendiente por activo. Mantener las órdenes cerradas para detectar mensajes antiguos. |
| Operaciones | V2 conserva `fleet_operations` y añade `inventory_changes` para F03. V3 registra también retirada y reincorporación y reserva cada UUID técnico en `withdrawal_orders`. La clave primaria combina actor y UUID. Guarda vehículo, acción, versión esperada, cuerpo normalizado, resultado e instante sin tokens. |
| Historial | Registro inmutable por vehículo y versión. Identificar las filas heredadas con una instantánea inicial, sin simular hechos previos ni publicar altas retrospectivas. |
| Outbox e Inbox | Identificador estable, versión, destino, intentos, fecha de próximo envío y confirmación. Deduplicación en cada consumidor por origen e identificador junto con el efecto local. |

**Transacción.** F03 confirma el activo y el resultado idempotente en una transacción. F06 incorpora historial y Outbox en la misma transacción. Serializar primero la operación, después bloquear el activo y comprobar la versión y la transición. Mantener el bloqueo por operación de F04. Escribir estado, resultado, historial y evento de forma atómica. No llamar al broker ni a otros servicios bajo bloqueo. Un fallo antes del commit debe dejar cero efectos. Para lotes, ordenar los bloqueos por UUID.

**Migración.** Ensayar sobre base vacía y copia V1 con asignaciones abiertas y liberadas. Comprobar recuentos, coherencia entre asignación activa y estado y claves repetidas antes de endurecer restricciones. Ante incoherencias, apartar los registros para conciliación. Desplegar primero lectores compatibles con los estados nuevos y retirar escritores antiguos antes de habilitarlos. Las versiones previas a F05 siempre liberan a `AVAILABLE` y son incompatibles con órdenes diferidas. Si hay que volver atrás tras activar las nuevas transiciones, detener escrituras y reconciliar antes de restaurar una versión compatible.

## Eventos y recuperación

Aplicar la [entrega fiable propuesta](../../../../docs/eventos.md#entrega-fiable-propuesta). Usar RabbitMQ local y Amazon MQ para RabbitMQ en AWS según ADR-06. Cada consumidor declara su cola duradera, reintentos y DLQ. El publicador toma eventos pendientes con concesión temporal recuperable, exige enrutamiento y confirmación del broker antes de marcarlos como enviados. Una confirmación perdida admite reentrega con el mismo identificador.

ADR-13 establece CloudEvents 1.0. Flota usa `source=/urbanmove/fleet`, `id` UUID, instante UTC, referencia de esquema versionado, `subject` del vehículo, correlación y tipo `urbanmove.fleet.<nombre>.v1`. En `data` incluir identificador, tipo, versión, estado resultante, retirada pendiente y referencia de operación cuando corresponda. Excluir credenciales, motivos libres y datos personales. Publicar una instantánea operativa por versión para reconstruir la disponibilidad. El historial y los costes tienen acceso independiente.

| Cambio confirmado | Nombre en v1 |
| --- | --- |
| Alta, edición, baja | `VehicleRegistered`, `VehicleUpdated`, `VehicleRetired` |
| Adquisición por lote | `VehiclePurchased` con [clave v2 independiente](acquisitions.md#persistencia-y-eventos) |
| Asignación y liberación | `VehicleAssigned`, `VehicleReleased` |
| Retirada diferida, retirada inmediata, reincorporación | `VehicleWithdrawalRequested`, `VehicleWithdrawnForMaintenance`, `VehicleReturnedToService` |

La liberación con retirada pendiente genera un solo `VehicleReleased` con estado final `WITHDRAWN` y la referencia de orden. Los consumidores leen el estado resultante. No inferir disponibilidad por el nombre del evento. Las compras y órdenes de traslado tienen secuencias propias separadas del vehículo.

- Consumir al menos una vez. Ignorar versiones ya aplicadas. Ante un salto, recuperar la instantánea del propietario y reconciliar el historial si el consumidor necesita todos los hechos. Nunca descartar un mensaje inválido en silencio.
- Limitar tiempos de espera y reintentos con espera creciente y variación aleatoria. Separar recursos del publicador y de la API. Persistir pendientes durante una caída del broker. Aislar mensajes no procesables en DLQ y reprocesar conservando su identidad. Definir por entorno los límites y la retención antes de activar la purga. La deduplicación debe cubrir todo el periodo de reentrega.
- Vigilar latencia y errores HTTP, conflictos, antigüedad del Outbox, duplicados, DLQ y duración de bloqueos. Correlacionar petición, transacción y consumo sin usar UUID como etiquetas de métricas. Una caída del broker con Outbox operativo degrada la entrega. La pérdida de PostgreSQL impide aceptar escrituras y debe reflejarse en la disponibilidad de la instancia.

## Integraciones posteriores

| Caso | Contrato funcional y estado |
| --- | --- |
| F09 | [Compra implementada](acquisitions.md) con UUID de lote, proveedor, moneda, costes exactos y lista de activos únicos. Validar todo el lote antes de incorporarlo en una transacción. Repetir con otra composición implica conflicto. Usar `VehiclePurchased` en lugar de `VehicleRegistered` para la versión inicial de cada activo de compra. Identificar el lote para evitar doble recuento en Analítica. |
| F10 | Propuesta identificada, origen, destino y responsable. Flota acepta o rechaza y reserva en exclusiva el vehículo para el traslado. Confirmar destino antes del cierre. Una cancelación con ubicación incierta pasa a conciliación. La función de recolocación propone, nunca modifica la base. |
| F11 | Reservas compensa una retención fallida liberando la misma asignación. Al iniciar viaje, serializa inicio y caducidad. Transferir el control a Viajes mediante una operación idempotente vinculada a la asignación vigente, sin liberar y volver a adquirir. Un vencimiento tardío no puede liberar el vehículo transferido. Ante acuse físico incierto conservar la exclusión y reconciliar según las [secuencias](../../../../docs/secuencias.md). |
| F12 | [Available vehicle search by zone](zone-search/README.md) under US-05 (#7), coordinated with Geolocation (#8). Implemented in Fleet 3.1.0 with authenticated batch queries, filtered pagination and failure handling. |

## Aplicación de los ADR

El [registro ADR](../../../../docs/adr/README.md) conserva la autoridad y los estados. ADR-01, 02, 06, 17 y 19 delimitan el servicio. ADR-20 y 21 siguen circunscritos a Viajes. Las dos primeras filas recogen decisiones aceptadas el 16 de diciembre de 2026. Las demás conservan su condición de propuestas.

| ADR | Aplicación a Flota | Evidencia o decisión pendiente |
| --- | --- | --- |
| [ADR-13](../../../../docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) y [ADR-16](../../../../docs/adr/ADR-16-arquitectura-hexagonal.md) | Diseñar contratos antes del código y aislar reglas de JDBC y Spring desde el primer incremento. | Probar compatibilidad, detección de ruptura y límites de dependencias en CI. |
| [ADR-14](../../../../docs/adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) | Aplicar exclusión, retirada diferida y transferencia de control sin liberar el activo. | Transiciones locales probadas en F05. Faltan las carreras distribuidas en F11. |
| 03 y 08 | Contratos síncronos para órdenes, eventos para hechos confirmados, Outbox e Inbox en F06. | Validar el esquema v1 con los consumidores y acordar retención y compensaciones. Dos despliegues de RabbitMQ no acreditan por sí solos dos implementaciones de mensajería. |
| 04 y 10 | Mínimo privilegio y tokens interoperables en F07. | Validar permisos negativos, migración de titulares y MFA. Ratificar emisores y comprobar la sustitución de proveedor sin cambiar casos de uso. |
| 05, 07 y 09 | Instrumentación abierta, CI reproducible y aislamiento de fallos desde F08. | Acordar umbrales de alerta y reintento. Inyectar fallos y observar la misma operación en ambos destinos. |
| 12 y 18 | Restauración medida y descubrimiento lógico en E2/E5/E7. | Medir RTO/RPO sin presentar objetivos como garantías. Reemplazar una réplica sin reconfigurar al consumidor y repetir con Reservas en F11. |
| 11 y 15 | Mantener señales IoT y retenciones fuera de Flota. | Para F11 ratificar el intercambio con Mantenimiento y la compensación de Reservas con Monedero. |

## Validación de la fase

Revisar con los responsables del dominio y sus consumidores las propuestas anteriores. Los límites de texto, permisos y nombres de eventos son decisiones de diseño propuestas. Antes de programar cada incremento, registrar los acuerdos y preparar ejemplos positivos, negativos y de repetición. La [batería del piloto](../../../../docs/pruebas-y-demostracion.md#piloto-de-flota) y los [criterios de cierre](../README.md#criterios-de-cierre-de-flota) mantienen las condiciones de aceptación.

## F11 contract proposal

See the [versioned handoff proposal](f11/README.md), [OpenAPI](../src/main/resources/static/openapi.yaml) and [acceptance scenarios](f11/acceptance.md). Preparation fences release before opening; transfer preserves the active assignment. Fleet implements these routes. Distributed coordination is pending.
