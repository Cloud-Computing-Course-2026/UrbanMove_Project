# Pruebas y demostración

Escenarios de aceptación derivados del [registro ADR](adr/README.md). Cada ejecución debe indicar revisión, entorno, datos, resultado y evidencia. El estado de una decisión se registra por separado del resultado de sus pruebas.

| Escenario | Comprobación | ADR |
| --- | --- | --- |
| Usuario y movilidad | Autenticación, reserva exclusiva, viaje, historial y compensaciones | 08, 10, 14 |
| Monedero | Retener, liberar y liquidar una sola vez, incluso con reintentos | 08, 15 |
| Coste del viaje | Conservar tarifa al inicio y calcular con precisión decimal | 20 |
| Mantenimiento e IoT | Cambiar simulador por dispositivo compatible y completar intervención | 11, 14 |
| Analítica | Reprocesar eventos, deduplicar y obtener indicadores reproducibles | 02, 13 |
| Mensajería | Caída del broker, recuperación de outbox, duplicados y cola por consumidor | 03, 08, 09 |
| Portabilidad | Mismos casos en local y AWS con las mismas reglas de negocio | 01, 16, 19 |
| Infraestructura | Aprovisionamiento, repetición, balanceo, aislamiento, recuperación y retirada de recursos según INF-01 a INF-12 | 06 |
| Identidad y seguridad | Dos proveedores OIDC y acceso limitado por servicio | 04, 10, 17 |
| Observabilidad | Misma traza en dos destinos y correlación de mensajes | 05 |
| Recuperación | Restaurar datos y medir RTO/RPO frente a 4 h / 1 h propuestos | 12 |
| Contratos y CI | Detectar cambios incompatibles y promover la misma imagen validada | 07, 13 |
| Descubrimiento | Reemplazar instancia sin modificar consumidores | 18 |

Identidad, Viajes y Flota tienen pruebas y workflows propios. Consultar sus README para ejecutarlos. [Flota](../applications/services/fleet/README.md#pruebas-con-postgresql-real) comprueba exclusión concurrente, idempotencia y rollback con PostgreSQL real; requiere una base desechable indicada mediante FLEET_TEST_DB_URL. Sus pruebas locales acreditan el alcance que efectivamente ejercitan. [Reservas](../applications/services/reservations/README.md#pruebas) prueba sus invariantes con PostgreSQL y un recorrido con Identidad y Flota reales. La demo de Viajes simula movilidad local y debe completarse con pruebas de integración remota.

## Entornos de referencia para validar portabilidad

Los destinos iniciales están aceptados en ADR-06. Su [inventario de recursos](adr/ADR-06-infraestructura-como-codigo-modular.md#recursos-seleccionados-por-entorno) es la fuente de las configuraciones objetivo. El entorno Compose implementado se describe en la [guía de despliegue](despliegue.md); Terraform y el despliegue AWS siguen pendientes.

Entornos de referencia:

- **Local:** configuración local de ADR-06 sobre Docker, independiente de una cuenta cloud. Compose se conserva durante su transición a Terraform.
- **AWS:** configuraciones aws-dev y aws-prod de ADR-06, con capacidades y requisitos de disponibilidad diferenciados.

Ambos deben ejecutar el mismo código de negocio, con contratos y pruebas de aceptación equivalentes.

Keycloak, Cognito, Mosquitto, AWS IoT Core y otros productos de los ADR propuestos no se consideran implantados ni seleccionados por esta lista. Sus pruebas se incorporarán al acordar sus contratos y adaptadores. EventBridge/SQS y MinIO siguen como alternativas frente a las selecciones iniciales de mensajería y almacenamiento del ADR-06.

Los [criterios INF-01 a INF-12](adr/ADR-06-infraestructura-como-codigo-modular.md#criterios-de-aceptación-y-evidencia-pendiente) están pendientes y se enlazan desde las entregas del [plan](plan-implementacion.md). Registrar por entorno las versiones, imágenes, casos ejecutados, fallos y dependencias bloqueantes. Las pruebas de mensajería, notificaciones, recuperación y flujos completos requieren funcionalidades disponibles; no se acreditan con health checks o un despliegue vacío. Las evidencias históricas siguientes conservan su alcance y no acreditan Terraform o AWS.

## Verificación de contratos, estados y dependencias

Decisiones aceptadas el 16 de diciembre de 2026. La tabla define la evidencia exigida por incremento. La [verificación de Flota](#cierre-de-f08) recoge las pruebas locales y de CI del núcleo. Cada servicio debe aportar su propia evidencia.

| Entrega | Control | Evidencia mínima |
| --- | --- | --- |
| E1 y cada cambio de interfaz | [ADR-13](adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) | Un ejemplo compatible pasa y una ruptura deliberada en la misma versión mayor falla. Comprobar HTTP, eventos, identidad en traducciones y comportamiento de consumidores antiguos. |
| E1 y cada cambio del núcleo | [ADR-16](adr/ADR-16-arquitectura-hexagonal.md) | ArchUnit o control equivalente detecta una dependencia prohibida introducida en un caso de prueba. Los casos de uso funcionan sin Spring ni infraestructura. Repetir con adaptadores reales y registrar excepciones heredadas. |
| F05 y E3 | [ADR-14](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) | Ejecutar la batería de Flota y, después, las carreras de reserva e inicio con reloj controlado. Interrumpir la transferencia de control y reiniciar. Verificar que la expiración y liberación tardías no afectan al viaje. Simular falta de acuse de apertura y cierre. |

El éxito de la PR #21 precede a estos controles. Solo sirve como línea base de regresión.

## Cobertura de las pruebas

Primera medición con JaCoCo ([ADR-24](adr/ADR-24-estrategia-de-pruebas.md#cobertura-con-jacoco)), tomada del CI el 28 de diciembre de 2026 sobre `51b3e02`. Solo mide: el build no falla por cobertura. Los umbrales están pendientes de acordar en el equipo.

Cada celda indica líneas / ramas. «Sin servicios» es lo que se obtiene en un equipo sin PostgreSQL ni RabbitMQ, donde parte de las pruebas se omite.

| Servicio | Pruebas sin servicios | Pruebas en el CI | Núcleo sin servicios | Núcleo en el CI | Completo sin servicios | Completo en el CI |
| --- | --- | --- | --- | --- | --- | --- |
| [Usuarios](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/52408842403) | 95 de 99 | 99 | 98,4 % / 92,9 % | 98,4 % / 92,9 % | 92,3 % / 84,7 % | 96,3 % / 87,1 % |
| [Flota](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/52408842551) | 29 de 85 | 85 | 61,3 % / 48,2 % | 99,2 % / 81,9 % | 23,2 % / 24,0 % | 93,4 % / 82,7 % |
| [Historial](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/52408842558) | 33 de 37 | 37 | 100 % / 100 % | 100 % / 100 % | 76,6 % / 88,5 % | 100 % / 88,5 % |
| [Viajes](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/52408842442) | 13 de 14 | 14 | 96,9 % / 78,6 % | 96,9 % / 78,6 % | 90,3 % / 73,2 % | 96,2 % / 78,6 % |
| Telemetría | 2 de 2 | 2, sin MongoDB real | No aplica | No aplica | 61,1 % / 50,0 % | Igual |

Las columnas sin servicios y Telemetría proceden de [Domains](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/52408842444). Telemetría no separa todavía un núcleo. Los otros nueve módulos no tienen pruebas y no generan informe; Reservas y Analítica ya tienen un controlador además de la clase de arranque.

El núcleo de Flota baja sin PostgreSQL porque gran parte de sus casos de uso solo se ejercita en las pruebas de integración. En servicios pequeños un solo `if` cambia varios puntos: el núcleo de Historial tiene 8 ramas y el de Viajes, 28.

Cada workflow muestra su tabla en el resumen de la ejecución y guarda el informe HTML como artefacto `*-coverage`. [Cómo obtenerla en local](../automations/integration/README.md#cobertura).

## Cierre de F08

El 28 de diciembre de 2026 se cerró [F08, issue #30](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/30) al integrar la [PR #63](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/pull/63) en `develop`. La revisión `b024323` y el commit de fusión `84beb4b` tienen el mismo contenido. La ejecución conjunta en local superó 76 pruebas Java y 43 pruebas Python. Los 15 controles de la PR pasaron.

| Criterio | Evidencia |
| --- | --- |
| Contratos y dependencias | [Fleet CI](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/52174802320) comprueba [compatibilidad](#compatibilidad-de-flota) y límites del núcleo con ArchUnit. |
| Migración, aislamiento y recuperación | [Migración desde V1](../applications/services/fleet/src/test/java/com/urbanmove/fleet/InventoryMigrationTest.java) sobre PostgreSQL. [Ejecución manual en GitHub Actions](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/52174800725) de [CH-FLT-01](#ch-flt-01) y [CH-FLT-02](#ch-flt-02) en Docker con el mismo commit. |
| Observabilidad | [Correlación HTTP, Outbox y consumidor](../applications/services/fleet/src/test/java/com/urbanmove/fleet/FleetRabbitTest.java), [salud y alertas](../applications/services/fleet/README.md#operación-de-f08) y [recuento de duplicados](#duplicados-de-flota). |

La verificación usa JWT de ensayo y un consumidor piloto. La integración con clientes reales, la restauración desde copia y la comparación con AWS se prueban por separado.

## Verificación de F09

La [PR #65](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/pull/65) incorporó las [compras por lote](../applications/services/fleet/docs/acquisitions.md) en `d85699d`. En esta revisión pasaron 85 pruebas de Flota, 99 de Identidad y Perfiles con PostgreSQL y RabbitMQ y 43 de automatización. La PR superó sus 15 controles. Estos recuentos corresponden a la revisión de F09 y no se suman a los de F08.

Las [pruebas de la API](../applications/services/fleet/src/test/java/com/urbanmove/fleet/FleetSecurityTest.java) comprueban el permiso `fleet.purchase` en las dos operaciones nuevas, los reintentos, la concurrencia y la reversión del lote. La [prueba de mensajería](../applications/services/fleet/src/test/java/com/urbanmove/fleet/FleetRabbitTest.java) verifica la entrega de `VehiclePurchased` y la deduplicación en el consumidor piloto. La ingesta por Analítica y la ejecución en AWS quedan pendientes.

## Piloto de Flota

Para reproducir el cierre del núcleo en Docker, ejecutar los casos 1 a 4. En el caso 3 el cliente accede a las dos réplicas mediante el mismo origen HTTPS de NGINX. La comprobación del balanceador gestionado, el emisor del otro entorno y la infraestructura del caso 5 corresponden a la comparación de portabilidad.

Batería del [primer piloto](plan-implementacion.md#piloto-de-flota). Ejecutar los mismos casos [F01–F08](../applications/services/fleet/README.md#núcleo-funcional) con datos equivalentes en Docker local y aws-dev. Mantener el digest OCI, la arquitectura de CPU y las capas de dominio y aplicación. Externalizar endpoints, credenciales y configuración. Usar cuentas y datos de prueba aislados.

1. **Preparación.** Aplicar las migraciones a una base limpia y a una copia V1 con una asignación activa. Verificar integridad y permisos. Probar que otro servicio no puede acceder a la base. Validar contratos y aislamiento del núcleo en CI.
2. **Inventario y permisos.** Registrar bicicleta y patinete, comprobar filtros y paginación, editar con versiones concurrentes y probar retirada, reincorporación y baja. Repetir con permisos insuficientes y token de otro entorno. Comparar códigos HTTP, versiones, historial y ausencia de efectos ante rechazo. Comprobar los [permisos de Flota](../applications/services/fleet/docs/especificacion.md#permisos-propuestos) por separado. Tras editar, cambiar de nuevo el activo y reenviar la primera edición. Verificar respuesta original, 409 con contenido diferente y 412 con otra clave sobre versión antigua. Revocar el permiso y exigir 403 incluso al repetir la petición original.
3. **Exclusión y recuperación.** Partir de un vehículo disponible en versión 0. Enviar dos asignaciones distintas a través de dos réplicas. Verificar un 201, un 409 y una sola asignación activa en versión 1. Perder la respuesta ganadora y retirar una réplica. Consultar y repetir por identificador a través del balanceador. Liberar dos veces, comprobar versión 2 y demostrar que una liberación tardía no modifica la siguiente asignación.
4. **Entrega fiable.** Inyectar un fallo antes de confirmar la transacción y verificar rollback completo. Detener el broker, confirmar un cambio y reiniciar el publicador. Recuperar la entrega, duplicarla y parar el consumidor tras persistir antes del acuse. Exigir un único efecto y el identificador original. Probar desorden, mensaje inválido, DLQ y reproceso según la [guía de eventos](eventos.md#entrega-fiable-propuesta).
5. **Operación.** Comprobar TLS, balanceo, retirada y reincorporación de réplicas, correlación entre petición y consumo y alarmas. Restaurar en PostgreSQL vacío, reconciliar activos, versiones, asignaciones, historial y eventos pendientes. Medir recuperación y repetir una operación anterior. Verificar que el siguiente plan Terraform no propone cambios inesperados.

**Caso adicional de F05, incluido en las pruebas locales y de ambos destinos.** Asignar un vehículo y registrar una orden de retirada mientras sigue asignado. Esperar 202 y comprobar que el reintento no avanza versión. Tras confirmar la orden pendiente, competir por liberar y reasignar. Debe quedar `WITHDRAWN`, sin asignación activa ni evento intermedio de disponibilidad. Verificar que la orden anterior no permite reincorporar el vehículo tras una nueva retirada. Probar también el orden inverso de confirmación según las [transiciones de Flota](estados.md#transiciones-de-flota).

Registrar por caso revisión, digest, entorno, fecha, resultado esperado y observado, omisiones y enlace a evidencia sin secretos. Comparar estados y efectos de negocio excluyendo metadatos de transporte. Un caso fallido, bloqueado u omitido en cualquiera de los dos entornos mantiene abierto el piloto. Repetir para F09–F11 al ampliar el servicio.

Esta evidencia contribuye a INF-01–06 e INF-08–12 solo en lo aplicable a Flota. El [ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#criterios-de-aceptación-y-evidencia-pendiente) conserva las comprobaciones globales de los demás servicios, funciones, correo y almacenes.

## Piloto de Estaciones

**Antecedente externo.** El informe de UrbanMove_Estaciones_0.1.0.zip describe compilación con javac, arranque y pruebas HTTP con H2, dos pruebas JUnit/ArchUnit, Outbox y AsyncAPI. Declara inicialización y formato de Terraform con validación bloqueada por sockets Unix. Docker con PostgreSQL y CI quedaron sin ejecutar y AWS era parcial. El paquete no está en esta copia. Estos resultados no acreditan el [módulo actual](../applications/services/stations/README.md).

**Batería pendiente** para los [incrementos del plan](plan-implementacion.md#piloto-de-estaciones). Usar datos desechables independientes por entorno.

1. Registrar el resultado inicial del reactor con JDK 21. Verificar con ArchUnit el aislamiento del núcleo y validar contratos y ejemplos. Preparar en PostgreSQL una estación con UUID conocido, capacidad 10, ocupación compatible y versión 1.
2. Probar lectura y escritura autenticadas, los errores del contrato y la ausencia de cambios ante rechazos. Cambiar a 12 y comprobar versión 2, ETag y un solo evento. Repetir con igual clave y después con otra clave y versión antigua. Esperar la respuesta original y 412 respectivamente.
3. Enviar dos cambios válidos con claves distintas sobre la versión 2. Esperar un 200, un 412 y versión final 3. Reintentar la primera escritura de la versión 1 y comprobar que devuelve la respuesta de versión 2 sin nuevos efectos. Repetir sin permiso para descartar que se omita la autorización.
4. En una ejecución independiente, detener el publicador antes del cambio a 12. Reiniciar aplicación y PostgreSQL conservando el volumen. Comprobar capacidad, respuesta idempotente y evento pendiente. Reanudar la publicación, duplicar la entrega y verificar un solo efecto persistido en versión 2. Probar versiones antiguas, saltos, reintentos, envío a DLQ y reproceso tras corregir la causa.
5. Verificar salud, disponibilidad para recibir tráfico y una traza desde HTTP hasta el consumidor. Repetir en Docker sin acceso a AWS real y en aws-dev con el mismo digest, semilla equivalente y tokens del emisor de cada entorno. Comparar códigos y resultados de dominio excluyendo metadatos de transporte.
6. Restaurar en una base vacía, comprobar capacidad y versión y medir la recuperación. Verificar en cada entorno que un segundo plan Terraform carece de cambios inesperados.

Registrar por hito fecha, revisión Git, entorno, digest, resultado y enlace al informe o ejecución de CI. Adjuntar traza anonimizada, evidencia de deduplicación, restauración y resumen de planes sin secretos. Identificar las comprobaciones omitidas o bloqueadas.

## Comprobaciones de portabilidad

Registrar evidencia antes de marcar una comprobación como superada.

- [ ] El dominio no importa SDK AWS.
- [ ] La aplicación no depende de adaptadores concretos.
- [ ] Las imágenes OCI funcionan en diferentes entornos.
- [ ] Los servicios se descubren por nombres lógicos.
- [ ] Las APIs y los eventos tienen contratos abiertos.
- [ ] Las bases de datos pueden exportarse y restaurarse.
- [ ] El Data Lake utiliza formatos abiertos.
- [ ] La autenticación funciona con dos proveedores OIDC.
- [ ] La mensajería es sustituible mediante adaptadores.
- [ ] La observabilidad utiliza OpenTelemetry.
- [ ] Terraform reproduce la infraestructura.
- [ ] Las pruebas de aceptación funcionan en local y AWS.
- [ ] Los microservicios se despliegan independientemente.
- [ ] ArchUnit valida las reglas de dependencia en todos los servicios Java. Flota cuenta con verificación local para su núcleo actual.

## Verificación de la reorganización del 14 de diciembre de 2026

- El reactor de los 13 módulos compila y supera verify con JDK 21. Los 69 ficheros Java y migraciones originales de Identidad/Viajes conservan su contenido.
- Usuarios ejecuta 36 pruebas, con una condicional de RabbitMQ omitida. Alquileres ejecuta 14, con una condicional omitida. Telemetría supera dos pruebas de reintento y conflicto.
- La canalización Python supera ocho pruebas de precisión monetaria, deduplicación, normalización, inmutabilidad, conflictos y fallos parciales.
- Un entorno Docker aislado arranca los 13 dominios y valida registro/login, ciclo de viaje idempotente, persistencia MongoDB y eventos reales hacia RabbitMQ/S3 y los tres marts PostgreSQL.
- La reentrega conserva los agregados y los tres marts comparten generación activa. Las 12 bases PostgreSQL y la denegación de acceso entre roles se comprueban en ejecución.
- Un PostgreSQL desechable verifica que la clonación conserva filas y bases fuente, permite repetir el script y mantiene el aislamiento.

Estas ejecuciones corresponden a datos de prueba. Los volúmenes de la demo existente conservan sus datos y requieren aplicar el procedimiento documentado para migrar una instalación anterior al entorno común.

Durante la integración se corrigieron los scripts Linux con finales LF, la inclusión de scripts de bootstrap en imágenes para soportar Google Drive, los pools JDBC compartiendo PostgreSQL y el esquema fijo del historial Flyway de Analítica tras reiniciar.

La imagen de producción de Analítica se construyó desde POM y fuentes, sin usar target del host. En el consumidor real, un evento con importe inválido se envió a la DLQ y el siguiente evento válido actualizó el mart.

## Verificación del catálogo de Flota

F02 se verificó en la rama `feature/fleet-catalog` sobre `5a8f9b1`. Maven con JDK 21 y PostgreSQL 17 Alpine desechable ejecutó 35 pruebas del módulo sin errores, fallos ni omisiones. Se mantienen los 26 casos anteriores y se incorporan tres de aplicación y seis de integración HTTP con PostgreSQL.

Los casos nuevos comprueban búsqueda por UUID, intersección de filtros, cambios de disponibilidad, exclusión de bajas, límites y errores 400. La paginación cubre identificadores a ambos lados del bit de signo, reintento de página, cambios de tamaño, última página completa y rechazo del cursor alterado o aplicado a otros filtros.

La comparación local de OpenAPI 1.1.0 con 1.0.0 verificó las rutas y componentes previos y resolvió las referencias internas. La PR #43 superó la CI. La comparación entre Docker y AWS queda pendiente.

## Verificación del inventario de Flota

La rama `feature/fleet-inventory` parte de `8ff6474`. Ejecutar [las pruebas con PostgreSQL desechable](../applications/services/fleet/README.md#pruebas-con-postgresql-real) con JDK 21. El comando de CI desde `applications/` es `./mvnw.cmd -B -ntp -pl services/fleet -am clean verify` en PowerShell. Sin `FLEET_TEST_DB_URL` se omiten las pruebas con base real.

La ejecución local sobre PostgreSQL 17 Alpine pasó 46 pruebas sin omisiones. Los 35 casos previos se amplían con dos de dominio, ocho de integración y una migración. Se verifican edición parcial, conservación de metadatos, validación, reintento tras otra escritura, aislamiento de claves por actor, concurrencia, reversión ante un fallo y baja irreversible. Las referencias de traslado, orden y cierre se simulan en tablas de Flota hasta F05 y F10.

`InventoryMigrationTest` crea un esquema temporal con V1, un activo asignado, una asignación activa, otra liberada y una operación previa. Tras migrar a V2 comprueba identidad, versión, metadatos sin inventar, operaciones y exclusión de una segunda asignación. La suite HTTP también arranca sobre una base vacía. La PR #46 superó la CI de F03. La verificación en AWS sigue pendiente.

## Verificación de la retirada de Flota

F05 en `feature/fleet-withdrawal` parte de `895d672`. Con JDK 21 y la [base desechable de PostgreSQL 17](../applications/services/fleet/README.md#pruebas-con-postgresql-real), ejecutar `./mvnw.cmd -B -ntp -pl services/fleet -am clean verify` desde `applications/` en PowerShell. Verificar que la URL de prueba apunta al contenedor temporal. Las pruebas vacían sus tablas.

Resultado local de 57 pruebas superadas sin omisiones, incluidas 32 de integración y dos de migración. V3 conserva las órdenes y resultados previos de V2. La comparación de OpenAPI 1.3.0 con 1.2.0 conserva las ocho operaciones y los campos anteriores y resuelve las referencias internas.

Se probó el 202 repetido antes y después de liberar, la reincorporación con la orden vigente, la exclusión de órdenes antiguas y la reversión de la operación ante un fallo de persistencia. Una restricción de prueba prohíbe incluso una escritura transitoria de `AVAILABLE` al liberar con retirada pendiente. Otra prueba hace competir liberación y nueva asignación, con 200 y 409 respectivamente. Las carreras con baja y con retirada también verifican estado y versión finales.

## Verificación de F06

Seguir las [instrucciones de Flota](../applications/services/fleet/README.md#pruebas-con-postgresql-real) con JDK 21, PostgreSQL 17 y RabbitMQ 4 desechables. Activar RUN_FLEET_RABBIT_TESTS y comprobar que FleetRabbitTest ejecuta cuatro casos. La suite cubre la migración con activos previos, rollback, repetición sin duplicar, historial paginado, contratos, falta de ruta, recuperación de la entrega, duplicados, desorden y reproceso desde DLQ.

Para reproducir el corte real en un entorno aislado con la cola piloto vacía y el envío activo, registrar un vehículo y esperar su confirmación. Detener solo RabbitMQ, editar el vehículo con su ETag y comprobar la versión 1 en la API y una fila pendiente en fleet_outbox. Reiniciar el mismo broker conservando su volumen y puerto. Esperar al siguiente reintento sin repetir la edición.

En la ejecución local las versiones 0 y 1 quedaron confirmadas, con dos mensajes en fleet.pilot y cero en fleet.pilot.dlq. La entrega a consumidores reales, la validación con Identidad desplegada y la equivalencia en AWS siguen pendientes.

## Verificación de la primera entrega de Flota

**Adaptación local al ADR-16, 16 de diciembre de 2026.** Sobre la base `4213b6d`, las diez pruebas de integración pasaron antes y después de separar el núcleo de JDBC. Con JDK 21 y PostgreSQL 17 Alpine en contenedor desechable, la [verificación limpia del módulo](../applications/services/fleet/README.md#pruebas-con-postgresql-real) completó 26 pruebas sin fallos, errores ni omisiones. Seis cubren dominio, seis aplicación y cuatro arquitectura, incluido un control negativo con JDBC. Este resultado corresponde al módulo de Flota en local. La CI de esta revisión y la portabilidad AWS siguen pendientes.

La [PR #21](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/pull/21) se integró el 16 de diciembre de 2026 mediante `4213b6d`. En la revisión `7b801f2` pasaron [Fleet CI](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/49851471877) con diez pruebas de PostgreSQL sin omisiones, [Domains](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/49851471742), [Identity CI](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/49851471696) y [Rides CI](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/actions/runs/49851471947) tras reintentar la descarga de Maven. Es la referencia de regresión para E0. La comparación Docker/AWS sigue pendiente.

El 14 de diciembre de 2026 se ejecutaron las diez pruebas de integración de Flota con PostgreSQL 17 desechable: todas pasaron sin omisiones. Cubren contratos HTTP, asignaciones concurrentes, reintentos idénticos y contradictorios, liberación concurrente, liberaciones antiguas y rollback al fallar escrituras de asignación o liberación. El reactor de los 13 módulos completó verify con 92 pruebas superadas y cinco pruebas condicionales existentes omitidas.

Una comprobación adicional con el JAR empaquetado y dos procesos JVM contra la misma base confirmó un único ganador al competir por un vehículo y la recuperación del resultado desde la otra réplica. Tras terminar ambos procesos por la fuerza y arrancar uno de nuevo, la asignación seguía ACTIVE; la liberación repetida conservó su resultado y un reintento de la asignación original devolvió RELEASED sin readquirir el vehículo. También se verificó la publicación del contrato OpenAPI. Se usaron exclusivamente datos desechables. Esto valida la transacción local de Flota; la coordinación con Reservas y Viajes sigue pendiente.

## Revisión documental del ADR-06 del 15 de diciembre de 2026

La revisión contrasta ADR-06 con el registro, AGENTS.md, arquitectura, despliegue, plan, funciones y guías afectadas. El ADR conserva la selección de recursos y la definición única de INF-01 a INF-12; el plan enlaza cada criterio con sus entregas y mantiene todas las verificaciones pendientes. Se comprueban fuentes ADR, enlaces locales y anclas, estados y conservación de los archivos no documentales. No se ejecutan Terraform, despliegues ni pruebas funcionales como parte de esta revisión documental.

La selección de Lambda para tres funciones puntuales mantiene la ingesta continua en ECS con RabbitMQ. La alternativa SQS/Lambda para el lago queda fuera del alcance inicial. E1 conserva el contraste de la rúbrica con el enunciado oficial. Los objetivos RTO/RPO del ADR-12 siguen propuestos.

## Pruebas del modelo híbrido

Ejecutar los siguientes casos de INF-03 e INF-06 en Docker y en AWS. Conservar el digest, el identificador de correlación, la entrada y el resultado observable por API. Todas las pruebas están pendientes.

| Función | Caso | Evidencia esperada |
|---|---|---|
| Caducidad | Repetir una ejecución con una reserva vencida y otra vigente. Simular pérdida de respuesta. | Solo caduca la vencida y se libera su asignación una vez. |
| Mantenimiento | Reentregar un lote con una alerta válida repetida y un mensaje inválido. | Una orden para la alerta que cumple las reglas, mensaje inválido aislado y avance de la cola. |
| Recolocación | Repetir la misma ventana con datos conocidos de Movilidad y otra sin demanda suficiente. | Una propuesta por caso aplicable y ninguna para la ventana sin demanda suficiente. |

En AWS verificar por separado el rechazo de la invocación por el destino y un fallo transitorio de la función tras aceptar la invocación. Comprobar reintentos, alertas y recuperación sin duplicar efectos. La ejecución manual de un handler no demuestra la integración del disparador.

## Compatibilidad de Flota

Para F08, ejecutar los [pasos de integración](../automations/integration/README.md#compatibilidad-de-flota) y después las [pruebas de Flota](../applications/services/fleet/README.md#pruebas-con-postgresql-real). La referencia local inicial es `9880840`, con OpenAPI 1.4.0, AsyncAPI de Flota 1.0.0 y el esquema de vehículo 1.0.0. En CI la referencia se obtiene del evento de GitHub.

La comparación de la versión actual debe terminar con código 0. En una copia temporal se admite añadir `color` opcional a la respuesta `Vehicle`. Eliminar `status` de propiedades y obligatorios debe terminar con código 1 aunque el documento siga siendo OpenAPI válido. Comprobar también que una referencia inexistente genera error. Estas pruebas se añaden a la verificación con PostgreSQL y RabbitMQ. Los escenarios con réplicas y la comparación con AWS se evalúan por separado.

## CH-FLT-01

[Ejecutar el ensayo aislado de RabbitMQ](../automations/integration/README.md#ch-flt-01). Cubre el corte del broker durante una edición dentro del caso 4 del piloto. El publicador permanece activo durante todo el ensayo.

1. Verificar la salud de Flota y RabbitMQ. Registrar una bicicleta y comprobar el alta en la cola duradera `fleet.pilot` y la confirmación en el Outbox.
2. Detener solo RabbitMQ y comprobar que está parado.
3. Enviar una sola edición con ETag y clave de idempotencia. Verificar modelo, versión 1, historial de alta y edición, evento sin confirmar y al menos un intento fallido con la concesión liberada.
4. Arrancar el mismo broker conservando su volumen. Esperar la recuperación sin volver a enviar la edición.
5. Contrastar las versiones, el vehículo, el origen, los tipos y los identificadores de ambos mensajes con el Outbox. Verificar que la DLQ está vacía y el historial sigue teniendo dos cambios.

**Resultado local.** Dos ejecuciones independientes desde la rama basada en `7524fde` terminaron con código 0. El primer evento de edición se confirmó en el intento 4 y el segundo en el 6. En ambos casos se conservó el identificador de la edición, con un alta, una actualización y cero mensajes en la DLQ. El número de intentos depende del tiempo de recuperación.

El recuento corresponde a estas ejecuciones. La entrega sigue siendo al menos una vez y los consumidores deben deduplicar. Quedan fuera del ensayo la caída del publicador o del consumidor, la pérdida de una réplica (CH-FLT-02) y la ejecución en AWS.

## Seguridad de Flota

[Pruebas de F07](../applications/services/fleet/src/test/java/com/urbanmove/fleet/FleetSecurityTest.java) con PostgreSQL desechable y JWT de prueba. Verifican los trece accesos de v2 sin credenciales y sin permisos, el rechazo de otro emisor, audiencia, firma o vigencia incorrectas, operaciones de personas y servicios, reintentos, bajas y titularidad. La transferencia a Viajes se simula preparando el titular en la base de prueba. No prueba el flujo distribuido de F11. La batería anterior conserva v1 en modo aislado.

## CH-FLT-02

[Ejecutar el escenario](../automations/integration/README.md#ch-flt-02). Hipótesis según ADR-14 y ADR-24: si el proceso ganador cae tras confirmar una asignación, otra réplica debe recuperarla por su identificador sin asignar dos veces el vehículo.

1. Comprobar la salud de las dos réplicas y el aislamiento de la base de Flota respecto a Reservas. Registrar un vehículo y lanzar dos solicitudes concurrentes. Exigir un 201 y un 409.
2. Identificar la réplica ganadora por la correlación del 201 en NGINX. Apagarla y verificar su retirada. Conservar solo los identificadores del cliente para la recuperación.
3. Consultar y repetir en la superviviente. Exigir 200, la misma operación activa y versión 1. Comprobar el conflicto de una segunda operación, liberar dos veces y exigir versión 2. Crear otra asignación.
4. Reiniciar el proceso interrumpido y esperar que ambas réplicas estén disponibles.
5. Repetir la liberación antigua desde la réplica recuperada. La nueva asignación debe seguir activa en versión 3 y el historial tener exactamente cuatro cambios.

Evidencia local en Docker con dos instancias de Flota, PostgreSQL 17 y RabbitMQ 4. Se observó el rechazo de acceso de Reservas a la base de Flota, un único ganador, recuperación por la superviviente y una liberación tardía inocua. La prueba empleó tokens de ensayo y un único origen HTTPS en NGINX. Se observaron lecturas en r1 y r2 antes del fallo, solo en r2 al retirar r1 y en ambas después de reincorporarla. La liberación tardía conservó la versión 3 y el historial de cuatro cambios. Quedan fuera los clientes reales, el DNS de despliegue y AWS.

## Duplicados de Flota

El [ensayo de integración](../applications/services/fleet/src/test/java/com/urbanmove/fleet/FleetRabbitTest.java) reproduce una confirmación perdida y una reentrega antes del acuse. Tres entregas de un evento producen una sola proyección y dos duplicados. Una transacción revertida no incrementa el contador.

Para comprobar el servicio empaquetado, usar una base y un broker desechables, con la cola vacía y sin otros consumidores. Habilitar el [consumidor piloto y las métricas](../applications/services/fleet/README.md#operación-de-f08) solo en la interfaz local. En Compose, añadir la configuración de exposición de Actuator mediante una sobrescritura aislada.

1. Consultar `/actuator/metrics/fleet.pilot.duplicates` y comprobar que `COUNT` empieza en cero.
2. Publicar tres veces el mismo `payload` del [ejemplo AsyncAPI](../applications/services/fleet/src/main/resources/static/asyncapi.yaml) en `fleet.events` con el tipo como clave de enrutamiento. Enviar después `{}` con la misma clave.
3. Esperar al consumo y a la actualización de estadísticas de RabbitMQ. Comprobar dos duplicados en Actuator, una fila en `fleet_pilot_inbox` y un mensaje en `fleet.pilot.dlq`.

Resultado local con el JAR de Flota, PostgreSQL 17 y RabbitMQ 4 en Docker. Se observaron los tres valores esperados.
