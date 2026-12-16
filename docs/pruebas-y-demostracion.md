# Pruebas y demostración

Escenarios de aceptación y verificación derivados del [registro ADR](adr/README.md). Cada ejecución debe indicar revisión, entorno, datos, resultado y evidencia. ADR-01/02/17 fijan dominios, persistencia y marts; ADR-06, aceptado el 15 de diciembre de 2026, fija infraestructura Docker/AWS. Los escenarios verifican su implementación pendiente; los otros criterios propuestos conservan el estado indicado en el registro.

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

Identidad, Viajes y Flota tienen pruebas y workflows propios. Consultar sus README para ejecutarlos. [Flota](../services/fleet/README.md#pruebas-con-postgresql-real) comprueba exclusión concurrente, idempotencia y rollback con PostgreSQL real; requiere una base desechable indicada mediante FLEET_TEST_DB_URL. Sus pruebas locales acreditan el alcance que efectivamente ejercitan. Reservas requiere completar lógica para probar sus invariantes. La demo de Viajes simula movilidad local y debe completarse con pruebas de integración remota.

## Entornos de referencia para validar portabilidad

Los destinos iniciales están aceptados en ADR-06. Su [inventario de recursos](adr/ADR-06-infraestructura-como-codigo-modular.md#recursos-seleccionados-por-entorno) es la fuente de las configuraciones objetivo. El entorno Compose implementado se describe en la [guía de despliegue](despliegue.md); Terraform y el despliegue AWS siguen pendientes.

Entornos de referencia:

- **Local:** configuración local de ADR-06 sobre Docker, independiente de una cuenta cloud. Compose se conserva durante su transición a Terraform.
- **AWS:** configuraciones aws-dev y aws-prod de ADR-06, con capacidades y requisitos de disponibilidad diferenciados.

Ambos deben ejecutar el mismo código de negocio, con contratos y pruebas de aceptación equivalentes.

Keycloak, Cognito, Mosquitto, AWS IoT Core y otros productos de los ADR propuestos no se consideran implantados ni seleccionados por esta lista. Sus pruebas se incorporarán al acordar sus contratos y adaptadores. EventBridge/SQS y MinIO siguen como alternativas frente a las selecciones iniciales de mensajería y almacenamiento del ADR-06.

Los [criterios INF-01 a INF-12](adr/ADR-06-infraestructura-como-codigo-modular.md#criterios-de-aceptación-y-evidencia-pendiente) están pendientes y se enlazan desde las entregas del [plan](plan-implementacion.md). Registrar por entorno las versiones, imágenes, casos ejecutados, fallos y dependencias bloqueantes. Las pruebas de mensajería, notificaciones, recuperación y flujos completos requieren funcionalidades disponibles; no se acreditan con health checks o un despliegue vacío. Las evidencias históricas siguientes conservan su alcance y no acreditan Terraform o AWS.

## Piloto de Estaciones

**Antecedente externo.** El informe de UrbanMove_Estaciones_0.1.0.zip describe compilación con javac, arranque y pruebas HTTP con H2, dos pruebas JUnit/ArchUnit, Outbox y AsyncAPI. Declara inicialización y formato de Terraform con validación bloqueada por sockets Unix. Docker con PostgreSQL y CI quedaron sin ejecutar y AWS era parcial. El paquete no está en esta copia. Estos resultados no acreditan el [módulo actual](../services/stations/README.md).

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
- [ ] ArchUnit valida las reglas de dependencia.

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

## Verificación de la primera entrega de Flota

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
