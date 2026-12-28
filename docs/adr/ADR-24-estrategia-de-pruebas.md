# ADR-24: Estrategia de pruebas, cobertura y fallos provocados

- Estado: Aceptado. Implementación y verificación pendientes
- Fecha de registro: 2026-12-21, por Alba
- Fecha de aceptación: 2026-12-21, por el equipo (Alba, Néstor y Alejandro)
- Alcance: Los 14 servicios Java, los procesos Python y el entorno de Compose
- Relacionados: prueba los mecanismos del [ADR-09](ADR-09-resiliencia-y-tolerancia-a-fallos.md); aplica [ADR-13](ADR-13-versionado-de-apis-y-contratos-abiertos.md), [ADR-14](ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md), [ADR-16](ADR-16-arquitectura-hexagonal.md) y [ADR-19](ADR-19-independencia-del-proveedor-cloud.md); se ejecuta desde la estructura del [ADR-23](ADR-23-estructura-del-repositorio.md); incidencia #16

## Contexto

El enunciado exige pruebas automáticas de varios microservicios en cada cambio (apartado 10), al menos cuatro mecanismos de tolerancia a fallos con dos escenarios probados (apartado 7.1) y un flujo de fallo controlado en la defensa (apartado 11.5).

La situación a 21 de diciembre de 2026 es desigual:

- Cinco de los 14 módulos tienen pruebas: Usuarios, Flota, Historial, Alquileres y Telemetría. Los otros nueve no tienen ninguna; la mayoría son todavía esqueletos.
- Ningún módulo mide cobertura.
- Usuarios, Flota, Historial y Alquileres ya prueban muchos caminos de error, pero cada uno con su criterio y sin una lista común.
- La caída del broker se prueba sobre todo con dobles o dentro de un solo servicio. No hay un escenario repetible con varios contenedores.
- `develop` no exige que las pruebas pasen para fusionar.

## Conceptos

| Concepto | Qué es | Para qué sirve | En UrbanMove |
| --- | --- | --- | --- |
| Prueba unitaria | Comprueba una regla sin Spring, base ni broker | Falla rápido y señala la regla rota | `VehicleTest`, `RecordUserActivityTest` |
| Prueba de integración | Comprueba un adaptador contra la tecnología real | Detecta errores de SQL, transacciones o mensajería que un doble oculta | `FleetIntegrationTest` con PostgreSQL |
| Prueba de contrato | Comprueba que mensajes y respuestas cumplen su esquema | Evita romper a otro servicio (ADR-13) | `FleetContractTest` |
| Cobertura | Porcentaje del código que ejecutan las pruebas. Por líneas, y por ramas: los dos caminos de cada `if` | Encontrar código sin probar. No demuestra que las comprobaciones sean buenas | No se mide |
| JaCoCo | Herramienta que mide la cobertura en Java con un agente que observa qué instrucciones se ejecutan | Informe por clase y capacidad de hacer fallar el build | Se añade con este ADR |
| Camino feliz y *red path* | El camino feliz es el uso correcto. El *red path* es todo lo que sale mal: datos inválidos, tokens caducados, mensajes repetidos | Los fallos en producción suelen estar ahí | `aRedeliveredEventIsNotRecordedTwice` |
| Prueba de caos | Provocar un fallo de infraestructura con el sistema en marcha y comprobar que se cumple una hipótesis escrita antes | Demostrar que la tolerancia a fallos funciona, no solo que está programada | Detener RabbitMQ y registrar un usuario |
| DLQ | Cola donde acaban los mensajes que no se pudieron procesar | No perderlos ni bloquear los siguientes | `urbanmove.history.user-registered.dlq` |
| Idempotencia | Repetir una operación da el mismo resultado que hacerla una vez | RabbitMQ puede entregar dos veces un mensaje | `processed_events` en Historial y Usuarios |

El *red path* y el caos se diferencian en dónde está el fallo. En el primero, la entrada es mala y la infraestructura funciona. En el segundo, la entrada es buena y falla la infraestructura.

## Decisión

### Niveles de prueba

| Nivel | Qué cubre | Dependencias | Cuándo se ejecuta |
| --- | --- | --- | --- |
| 1. Unitarias y arquitectura | Dominio, casos de uso y reglas de ArchUnit | Ninguna | Cada push |
| 2. Integración y contratos | Adaptadores HTTP, JDBC y RabbitMQ | PostgreSQL, RabbitMQ o MongoDB reales y desechables | Cada push y PR |
| 3. *Red path* | Los casos `RP` de este ADR | Las del nivel 1 o 2 | Cada push y PR |
| 4. Caos | Los casos `CH` de este ADR | Compose completo | PR hacia main y ejecución manual |
| 5. Carga | Reservas y viajes con Locust, como en la P11 | Entorno desplegado | Bajo demanda |

Los niveles 1 a 3 bloquean la fusión. Se colocan al principio para detectar el fallo cuanto antes, lo que en clase se llama *shift left* (Automatización del ciclo de vida, p. 48). El caos tarda más porque arranca varios contenedores y espera reintentos, por lo que no se ejecuta en cada push.

### Cobertura con JaCoCo

Los umbrales definitivos se fijan tras la primera medición, en la PR que añada JaCoCo, y se anotan en este ADR. La tabla recoge los valores de referencia con los que se comparará esa medición; todavía no son obligatorios.

| Ámbito | Líneas (referencia) | Ramas (referencia) | Motivo |
| --- | --- | --- | --- |
| Núcleo: dominio y casos de uso | 90 % | 80 % | Contiene las reglas de negocio y se prueba sin infraestructura |
| Servicio completo | 80 % | 70 % | Incluye adaptadores, donde parte del código es configuración |

Una vez fijado el umbral, si un servicio queda por debajo, `verify` falla. No se exige el 100 % porque llevaría a escribir pruebas de *getters* y configuración que no detectan errores.

Reglas de aplicación:

- **Qué paquetes son el núcleo.** `domain` y `application` en Flota, Historial y los servicios nuevos. En Usuarios, `model` y `tasks`, porque allí `application` es la capa HTTP. En Viajes, `model` y `service` (ADR-21).
- **Exclusiones.** Solo la clase de arranque `*Application`. Cualquier otra exclusión se justifica en la PR.
- **Dónde se comprueba cada umbral.** El del núcleo, siempre, también en un equipo sin Docker. El del servicio completo, en el CI con bases y brokers reales: sin PostgreSQL, Flota omite 42 de sus 67 pruebas y su cobertura saldría baja sin que falte ninguna prueba.
- **Adopción.** Primero se mide y después se fija. Si un servicio no llega a la referencia, su umbral parte del valor medido, con responsable y fecha. Un umbral fijado puede subir, nunca bajar.
- **Módulos sin pruebas.** JaCoCo omite la comprobación si no hay datos de ejecución, de modo que un módulo sin pruebas pasaría. `integration/` comprueba que todo módulo con clases aparte de la de arranque genere su informe, y falla si no existe. Un esqueleto con solo la clase de arranque queda exento hasta su primera funcionalidad.
- **Configuración.** En el POM padre, y repetida en Usuarios y Viajes, que tienen otro padre. El `argLine` de Surefire debe incluir `@{argLine}` para no anular el agente de JaCoCo. Con JDK 21 se necesita JaCoCo 0.8.11 o posterior.
- **Python.** JaCoCo solo mide Java. Para `lambdas/` se usará `coverage.py` en los módulos con lógica, con una referencia del 80 % de líneas que se fija del mismo modo.

### Reglas de las pruebas de fallos

Cada caso declara hipótesis, fallo provocado, resultado esperado y recuperación. Un caso de caos sigue siempre estos pasos:

1. Comprobar que el sistema está sano.
2. Provocar un único fallo.
3. Verificar qué sigue funcionando.
4. Retirar el fallo.
5. Verificar que no se ha perdido ni duplicado nada.

| Fallo | Cómo se provoca |
| --- | --- |
| Broker o base caídos | `docker compose stop rabbitmq` y `start` después, conservando el volumen |
| Dependencia que no responde | `docker compose pause`: la conexión sigue abierta, pero nadie contesta. Prueba los *timeouts* |
| Latencia | Toxiproxy, un proxy que se coloca entre el servicio y su dependencia y retrasa el tráfico |
| Mensaje duplicado | Publicar dos veces el mismo identificador |
| Mensajes desordenados | Publicar primero el hecho más reciente |
| Mensaje inválido | Publicar un cuerpo mal formado o sin campos obligatorios |
| Token inválido | Sin token, caducado, con la firma alterada o de otro emisor |
| Muerte del proceso | `docker compose kill` entre el guardado y la confirmación |

Las pruebas usan datos desechables y credenciales generadas para la ejecución o leídas de GitHub Secrets. Nunca se ejecutan contra un entorno con datos reales.

## Casos por servicio

«Hecho» indica que ya existe una prueba automática. «Nuevo» se puede escribir con el código actual. «Con la función» se exige en la PR que implemente esa funcionalidad.

### Servicios con lógica

| ID | Caso | Resultado esperado | Estado |
| --- | --- | --- | --- |
| RP-USR-01 | Token ausente, caducado, alterado o con formato antiguo | 401 sin efectos | Hecho |
| RP-USR-02 | `UserRegistered` repetido, o recibido después de crear el perfil | Un solo perfil, sin sobrescribir datos | Hecho |
| RP-USR-03 | Mensaje inválido en la cola de Perfiles | A la DLQ sin reintentos | Hecho |
| CH-USR-01 | RabbitMQ detenido durante un registro | 201 al usuario, evento pendiente en la outbox y publicado al volver el broker | Nuevo con contenedores; hecho con un doble |
| CH-USR-02 | PostgreSQL detenido durante un login | Error controlado antes del *timeout*, y recuperación sin reiniciar | Nuevo |
| RP-HIS-01 | Evento repetido y eventos desordenados | Una entrada por hecho, ordenadas por cuándo ocurrieron | Hecho |
| RP-HIS-02 | Token inválido, o usuario que consulta el historial | 401, y cada usuario solo ve lo suyo | Hecho |
| RP-HIS-03 | Fallo temporal y fallo persistente | Se recupera en un reintento, o acaba en la DLQ tras tres | Hecho |
| CH-HIS-01 | Historial detenido mientras se registran usuarios | El registro no se ve afectado; al volver, procesa lo acumulado | Nuevo |
| CH-HIS-02 | PostgreSQL detenido más de los 7 segundos que suman los reintentos | El evento pasa a la DLQ y se puede reprocesar sin duplicar | Nuevo; requiere un script de reproceso |
| RP-FLT-01 | Dos asignaciones simultáneas del mismo vehículo | Una gana y la otra recibe 409 | Hecho |
| RP-FLT-02 | Misma clave con otro contenido, o versión antigua | 409 o 412 sin efectos | Hecho |
| RP-FLT-03 | Evento inválido, duplicado o con salto de versión | DLQ, un solo efecto, o reconstrucción desde la API | Hecho |
| CH-FLT-01 | RabbitMQ detenido durante una edición | Cambio guardado y evento pendiente hasta recuperar el broker | [Automatizado y verificado en Docker local](../pruebas-y-demostracion.md#ch-flt-01) |
| CH-FLT-02 | Una réplica muere tras asignar un vehículo | La otra réplica conserva la asignación | [Automatizado y verificado en Docker local](../pruebas-y-demostracion.md#ch-flt-02) |
| RP-VIA-01 | Inicio repetido, o dos inicios simultáneos del mismo vehículo | Un viaje y un evento | Hecho |
| RP-VIA-02 | Reserva caducada, ajena o ya consumida | Rechazo sin iniciar el viaje | Hecho con la demo |
| CH-VIA-01 | RabbitMQ detenido al finalizar un viaje | El viaje termina y el evento conserva su identificador al reintentar | Nuevo con contenedores; hecho con un doble |
| CH-VIA-02 | Flota responde con latencia o no responde | *Timeout* y error claro, sin cobrar ni dejar el viaje a medias | Con la función |
| RP-TEL-01 | Medición repetida, y mismo identificador con otros datos | Aceptada sin duplicar, o conflicto | Hecho |
| CH-TEL-01 | MongoDB detenido al enviar una medición | Error controlado; el reintento del dispositivo no duplica | Nuevo |

### Servicios pendientes de implementar

| ID | Servicio | *Red path* | Caos |
| --- | --- | --- | --- |
| RES | Reservas | Dos reservas del mismo vehículo, cancelar una caducada, clave de idempotencia repetida, caducidad que compite con el inicio (ADR-14) | Flota caída al reservar: no queda reserva sin vehículo ni vehículo retenido |
| MAN | Mantenimiento | `VehicleBatteryLow` repetido crea una sola orden; transición de estado no permitida | Broker caído al cerrar una orden: el cierre se conserva y se publica después |
| MON | Monedero | Retener o liquidar dos veces, saldo insuficiente, importe inválido | Base caída a mitad de una liquidación: todo o nada |
| TAR | Tarifas | Versiones solapadas, consulta sin tarifa vigente, publicación sin permiso | Tarifas caída: el viaje iniciado conserva su tarifa (ADR-20) |
| EST | Estaciones | Capacidad negativa, versión antigua, clave repetida | Publicador detenido: la capacidad se guarda y el evento queda pendiente |
| GEO | Geolocalización | Coordenadas fuera de rango, zona inexistente, punto en el límite | Servicio lento: quien consulta aplica su *timeout* |
| NOT | Notificaciones | Evento repetido envía un solo aviso; destinatario inválido | Servidor de correo caído: reintentos limitados y ningún flujo de negocio bloqueado |
| ANA | Analítica (consulta) | Mart inexistente, y mart sin datos con 503 | Base caída: el dashboard muestra el error y las reservas siguen |
| ADM | Administración | Acceso sin rol de administrador, filtros inválidos | Base caída: la auditoría no detiene la operación auditada |

### Procesos Python

| ID | Caso | Resultado esperado | Estado |
| --- | --- | --- | --- |
| RP-LAK-01 | Evento duplicado, con importe inválido o contradictorio | Sin doble recuento y sin activar un mart incorrecto | Hecho |
| CH-LAK-01 | PostgreSQL de Analítica detenido | El evento no se pierde y los marts se actualizan al volver | Nuevo. Hoy se reencola sin límite: decidir un máximo |
| RP-EXP-01 | Reservas responde con un error a `reservation_expiry` | La función falla de forma visible para que se reintente (ADR-06) | Nuevo. Hoy devuelve un resultado normal con código 500 |
| RP-MNT-01 | Lote con una alerta repetida y un mensaje inválido | Una orden y el mensaje inválido aislado | Con la función |
| RP-REC-01 | Misma ventana de demanda procesada dos veces | Una sola propuesta de recolocación | Con la función |

Los dos escenarios que se presentan como evidencia del enunciado son **CH-HIS-01**, que el propio enunciado pone como ejemplo, y **CH-USR-01**. Ambos se pueden automatizar sin esperar a otros servicios y sirven para el flujo de fallo controlado del apartado 11.5.

## Alternativas

- **No fijar umbral y solo publicar el informe.** Nadie está obligado a mirarlo y la cobertura baja sin que se note.
- **Un único umbral para todo el servicio.** Permite compensar un dominio mal probado con adaptadores muy cubiertos.
- **Exigir el 80 % desde el primer día sin medir.** Podría bloquear a todo el equipo por código anterior a la norma.
- **SonarQube.** Ofrece más análisis, pero requiere otro servidor o una cuenta externa.
- **Testcontainers para arrancar las dependencias.** Es válido, pero el equipo ya usa contenedores de servicio en GitHub Actions y Compose. Añadirlo duplicaría el mecanismo.
- **Chaos Monkey o AWS Fault Injection Service.** El primero actúa dentro de Spring y no prueba una caída real; el segundo necesita AWS y no cumple el ADR-19, que exige pruebas ejecutables sin cuenta cloud.
- **Provocar los fallos a mano en la defensa.** No deja evidencia repetible.

## Consecuencias

- Un cambio que reduce la cobertura o rompe la recuperación se detecta en la PR.
- Los fallos se describen igual en todos los servicios y sirven de guion para la defensa.
- El CI tarda más. El caos se separa para no retrasar cada push.
- Los nueve módulos sin pruebas tendrán que incorporarlas con su primera funcionalidad.
- Un porcentaje alto no garantiza buenas pruebas. La revisión de la PR sigue comprobando qué se afirma en cada una.
- Que un caso figure aquí no aprueba los mecanismos del ADR-09, que sigue propuesto.

## Origen de cada elección

| Elección | Origen |
| --- | --- |
| Pruebas en cada cambio, mecanismos de tolerancia y dos fallos probados | Enunciado, apartados 7.1, 10 y 11.5 |
| Pruebas automáticas que bloquean el despliegue y *shift left* | Clase: P12 y Automatización del ciclo de vida, p. 37-48 |
| Comprobación de salud y pruebas de carga con Locust | Clase: P11 |
| DLQ, reproceso de eventos e idempotencia | Clase: P10 (archivo y *replay*) y AWS Academy Cloud Architecting, módulo 13 |
| JaCoCo con umbral que falla, pruebas de caos y *red path* | Propuesta del profesor |
| Valores de referencia 90/80 y 80/70, `coverage.py` y Toxiproxy | Sugerencia propia: ni el enunciado ni la clase fijan cifras o herramientas |

Toxiproxy hace falta porque Compose permite detener o congelar un contenedor, pero no retrasar sus respuestas.

## Verificación y seguimiento

Las pruebas marcadas como «Hecho» existen en el repositorio y se ejecutan en los workflows de cada servicio, salvo las indicadas como hechas a mano, documentadas en la [guía de pruebas](../pruebas-y-demostracion.md). Lo demás está pendiente. La [primera medición de cobertura](../pruebas-y-demostracion.md#cobertura-de-las-pruebas) es del 28 de diciembre de 2026; los umbrales siguen sin acordar. La decisión se considera aplicada cuando:

- Existe una primera medición por servicio y los umbrales fijados a partir de ella están anotados en este ADR.
- Bajar la cobertura a propósito en una rama de prueba hace fallar el build.
- Un módulo con lógica y sin pruebas hace fallar la integración.
- CH-HIS-01 y CH-USR-01 se ejecutan con un comando y dejan su resultado como artefacto.
- `develop` exige los controles en verde antes de fusionar, como pide la incidencia #16.

Revisar los umbrales cuando Reservas y Viajes estén integrados.
