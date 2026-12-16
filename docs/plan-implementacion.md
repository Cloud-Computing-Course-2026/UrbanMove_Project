# Plan de Implementación y Reparto de Tareas

Actualizado el 16 de diciembre de 2026. El [registro ADR](adr/README.md) conserva el estado de cada decisión. Las entregas requieren evidencia de ejecución para darse por cerradas.

## Reparto y coordinación

- **Persona A**: App de usuarios, identidad, perfiles, reservas, viajes y pruebas.
- **Persona B**: App de mantenimiento, inventario, disponibilidad, incidencias, mantenimiento, recolocación y Lambdas.
- **Persona C**: Historial, Data Lake, data marts, analítica operacional y dashboard.

Infraestructura/DevOps es una responsabilidad transversal: módulos Terraform, redes, balanceo, estados, secretos, permisos y pipelines deben tener un coordinador identificado antes de empezar su implementación. Esa asignación individual está pendiente; este plan no atribuye una persona sin acuerdo del equipo. Las personas A, B y C aportarán contratos y requisitos de sus servicios y participarán en las pruebas funcionales. El responsable de cada entrega se registrará en su tarea o PR.

## Punto de partida

- El reactor agrega los trece dominios; existen aislamiento de datos, persistencia políglota y tres marts conforme a ADR-01/02/17. Las instalaciones anteriores mantienen la [migración de datos](migracion-dominios.md) como tarea propia.
- Flota dispone de [alta, consulta, asignación exclusiva y liberación idempotente](../services/fleet/README.md). Debe consolidarse su entrega mediante revisión, commit y PR conservando las pruebas existentes.
- Reservas sigue con respuestas 501 y Viajes conserva su gateway demo. La integración remota de movilidad requiere contratos, transiciones y recuperación persistente.
- Compose y sus scripts son el entorno implementado. Los módulos Terraform, el balanceador común y el despliegue AWS del ADR-06 están pendientes. Notificaciones dispone de arranque y esquema, sin entregas funcionales.
- La aceptación de ADR-06 cierra el diseño de infraestructura, no su implementación ni la aceptación de los otros ADR propuestos.

## Entregas y dependencias

Los recursos y las garantías se consultan en [ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#recursos-seleccionados-por-entorno). Los identificadores INF enlazan a sus [criterios canónicos](adr/ADR-06-infraestructura-como-codigo-modular.md#criterios-de-aceptación-y-evidencia-pendiente); no se redefinen aquí.

| Entrega | Trabajo previsto | Dependencias | Cierre y evidencia |
| --- | --- | --- | --- |
| E0. Consolidación | Revisar y consolidar Flota mediante PR; conservar pruebas de Usuarios, Viajes, Telemetría y Analítica y registrar la revisión de referencia. | Cambios actuales de Flota. | CI y revisión correctos, sin regresiones del alcance funcional existente. |
| E1. Preparación de infraestructura | Designar coordinación; contrastar enunciado y rúbrica previa; definir interfaces de módulos, nombres y configuraciones de entorno; fijar versiones e imágenes. Diseñar separación de estados, bootstrap, permisos, secretos, presupuesto y prerrequisitos AWS. Preparar validaciones Terraform en PR. | ADR-06 aceptado; contratos actuales de servicios e inventario de recursos existentes. | Diseño ejecutable y trazable, requisitos y costes documentados, validación y revisión del plan previstas (INF-12). |
| E2. Terraform Docker local | Implementar bootstrap local y módulos de red, cómputo, balanceador NGINX/TLS, PostgreSQL, MongoDB, RabbitMQ, LocalStack, Mailpit y observabilidad; definir trabajos de inicialización, planificador y adaptador de cola para las funciones locales. Mantener topologías por consumidor y migraciones por servicio. | E1; imágenes existentes y configuración externa. | Creación desde cero, repetición sin cambios inesperados, aislamiento y balanceo local; probar importación o migración con copias desechables (INF-01/02/04/05/11). |
| E3. Movilidad integrada | Concretar y ratificar los contratos aplicables de ADR-03/08/13/14; implementar Reservas, caducidad y cancelación; integrar Flota y Viajes con recuperación persistente, manteniendo el gateway demo. | E0 y contratos acordados. Puede avanzar mientras se prepara E2. | Reserva, inicio y fin de viaje, exclusión, reintentos, caídas y compensaciones con evidencia funcional. Conservar tarifa y organización de ADR-20/21. |
| E4. Eventos, notificaciones y funciones | Completar Notificaciones, Mailpit/SES, reintentos, DLQ y resultados ambiguos. Integrar las tres funciones en Docker y ampliar los eventos de los marts. | E2 y contratos de cada función. E3 para caducidad. Telemetría y Mantenimiento para alertas. Analítica y Flota para recolocación. | Comprobar correo local, recuperación de consumidores y efectos idempotentes de cada función (INF-03/06/07). |
| E5. Terraform AWS desarrollo | Implementar backend S3 protegido y módulos AWS del inventario de ADR-06: red, ECS/ECR/ALB, descubrimiento, datos, mensajería, correo, Lambda, EventBridge Scheduler, enlace de Amazon MQ con Lambda, observabilidad y seguridad. Aprovisionar aws-dev y promover los mismos digests de imágenes. | E1/E2; permisos, cuotas, presupuesto, certificados y remitentes verificados. E3/E4 para los casos funcionales completos. | Aprovisionamiento repetible y aplicación revisada mediante PR; aislamiento, correo autorizado y pruebas de los tres disparadores y comparación con Docker (INF-01/02/03/04/05/06/07/09/12). |
| E6. Configuración de producción | Parametrizar redundancia, réplicas, zonas, copias, retenciones, protección de datos y alertas según ADR-06. Preparar procedimientos de operación, actualización y destrucción diferenciada. | E5 validada; dimensionamiento y costes revisados; requisitos pendientes de ADR-09/12 concretados. | Configuración revisada y pruebas de fallos/restauración en un entorno autorizado. Producción solo se aplica con aprobación explícita; configuración escrita no equivale a disponibilidad verificada. |
| E7. Portabilidad y recuperación | Completar la matriz de evidencias, probar restauraciones de PostgreSQL/MongoDB/lago, reconstruir marts y medir RTO/RPO. Verificar retirada de aplicaciones, protección de almacenes y aislamiento de estados. | E2/E5 y funcionalidades bajo prueba disponibles; E6 para garantías específicas de producción. | INF-01 a INF-12 con resultados por entorno; los casos no ejecutados o bloqueados quedan pendientes. ADR-19 exige comportamiento equivalente sin cambiar dominio ni aplicación. |

La línea inmediata combina E0/E1 con los contratos de E3. Antes de integrar movilidad, acordar cómo representar los identificadores de Reservas y Viajes, normalizar BIKE/BICYCLE y verificar que la exclusión cubra todos los estados que bloquean el vehículo. Incorporar CI desde el primer incremento.

## Piloto de Estaciones

Propuesta de primera verificación de portabilidad dentro de las entregas existentes. Se reutilizará [Estaciones](../services/stations/README.md) sin crear otro módulo. El alcance se limita a modificar y consultar capacidad y comprobar un efecto en un consumidor de prueba. IoT, Analítica y Monedero conservan sus entregas propias.

| Entrega | Incremento y condición de avance |
| --- | --- |
| E0 | Comparación documental realizada el 16 de diciembre. Quedan la revisión de Flota y una ejecución de referencia del reactor antes de cambiar código. |
| E1 | Acordar contratos y perfil de identidad. Definir pruebas de arquitectura y aceptación. Revisar inventario, costes y permisos de ambos destinos. |
| E2 | Ampliar el módulo y verificarlo con PostgreSQL y Compose. Después repetir en Docker gestionado por Terraform, con migración incremental y persistencia tras reinicio. |
| E4 | Conectar publicador, cola y consumidor. Verificar recuperación, autorización y trazabilidad antes de promover la imagen. |
| E5 | Repetir en aws-dev con el mismo digest y configuración propia. Este subconjunto puede probarse cuando sus dependencias estén listas, aunque queden flujos de movilidad y funciones pendientes. |
| E7 | Comparar resultados y restaurar en destino vacío. Registrar diferencias antes de extender el patrón al resto de servicios. |

Solo se ha completado la integración documental del piloto. La [batería de aceptación](pruebas-y-demostracion.md#piloto-de-estaciones) y el cierre global de E0 a E7 siguen pendientes.

La CI del piloto deberá compilar, ejecutar pruebas, comprobar formato e inicialización sin backend, validar Terraform para ambos destinos y ejecutar la integración Docker en un entorno desechable.

## Trazabilidad de los criterios de infraestructura

La definición de cada criterio permanece únicamente en [ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#criterios-de-aceptación-y-evidencia-pendiente). Esta tabla asigna sus verificaciones a entregas; no registra pruebas ya ejecutadas.

| Criterio | Entregas que preparan o ejecutan la comprobación | Estado de verificación |
| --- | --- | --- |
| INF-01 | E2 local, E5 AWS; E7 consolida evidencia | Pendiente |
| INF-02 | E2 local, E5 AWS; E7 consolida evidencia | Pendiente |
| INF-03 | E5 y E7, con funcionalidades de E3/E4 disponibles | Pendiente |
| INF-04 | E2 local y E5 AWS; E6 para garantías específicas de producción | Pendiente |
| INF-05 | E2 y E5, con permisos y pruebas negativas por servicio | Pendiente |
| INF-06 | E4 y E5 prueban reentregas, lotes y fallos de ejecución de las funciones. E7 contrasta ambos entornos. | Pendiente |
| INF-07 | E4 local y E5 AWS, con autorizaciones SES y adaptadores disponibles | Pendiente |
| INF-08 | E6 prepara procedimientos; E7 ejecuta restauraciones y mide resultados | Pendiente |
| INF-09 | E2 y E5 preparan destinos; E7 verifica la operación instrumentada | Pendiente |
| INF-10 | E2/E5 preparan protecciones; E7 prueba retirada y destrucción desechable | Pendiente |
| INF-11 | E2 verifica transición con datos de prueba; E7 conserva evidencia | Pendiente |
| INF-12 | E1 prepara el flujo; E2/E5 lo ejercitan y E6 comprueba aprobación de producción | Pendiente |

## Trabajo funcional adicional

Completar Monedero y Tarifas conforme a los contratos económicos que se ratifiquen, además de Estaciones, Geolocalización, Mantenimiento, las operaciones pendientes de Flota, Telemetría y Administración. Incorporar sus adaptadores y recursos a las configuraciones ya definidas, sin añadir dominios fuera de los trece aceptados. La planificación detallada de cada caso se hará mediante tareas con dueño, dependencias, contrato y pruebas de aceptación. Los objetivos de infraestructura no sustituyen esa entrega funcional.

## Dependencias arquitectónicas

ADR-01/02/06/17 fijan dominios, datos e infraestructura; ADR-19 exige independencia del proveedor y ADR-20/21 conservan decisiones de Viajes. Siguen propuestos ADR-03 a ADR-05, ADR-07 a ADR-16 y ADR-18. Deben ratificarse los aspectos aplicables de comunicación, seguridad, observabilidad, CI/CD, consistencia, resiliencia, identidad, IoT, recuperación, contratos, movilidad, monedero, separación por puertos y descubrimiento sin presentar sus propuestas completas como aceptadas por ADR-06.

Las selecciones iniciales de recursos y transporte son las de ADR-06. Los catálogos de alternativas no cambian esa selección: EventBridge/SQS, DynamoDB, otros motores analíticos, otros orquestadores y otros clouds requieren decisión y pruebas antes de sustituir un recurso. Los RTO/RPO de ADR-12 siguen siendo objetivos propuestos; la redundancia o una copia creada no acreditan su cumplimiento.

E1 contrastará con el enunciado oficial los mínimos y evidencias de la [rúbrica previa](rubrica.md). La selección de Lambda ya está aceptada en el [modelo híbrido del ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones). E4 preparará la lógica y los adaptadores locales, E5 integrará los disparadores reales y E7 comparará los resultados. El cumplimiento académico requiere evidencia de ejecución.

## Reglas de ejecución y seguimiento

- Registrar por entrega su responsable, tarea/PR, revisión, configuración de entorno, imágenes, comprobaciones y evidencia. Estado inicial de E0 a E7: pendiente de cierre; la aceptación de ADR-06 es el prerrequisito ya cumplido.
- Conservar Compose y sus datos durante la transición. Terraform solo adopta recursos mediante importación verificada o migración explícita. No borrar volúmenes para simular una instalación nueva sobre datos existentes.
- Separar configuración de infraestructura, inicialización idempotente, migraciones Flyway y topologías propiedad de cada consumidor; evitar dos gestores sobre el mismo recurso.
- Separar estados y permisos de bootstrap, datos y aplicaciones por entorno. Excluir estados, planes sensibles y secretos de Git y de artefactos abiertos.
- Tratar validación de dominio, certificados y remitentes, restricciones de la cuenta y autorizaciones SES como prerrequisitos documentados; no asumir que Terraform los resuelve automáticamente.
- Revisar los planes Terraform en PR y controlar su aplicación por entorno.
- Aplicar la [guía de pruebas](pruebas-y-demostracion.md). Una funcionalidad o prueba pendiente se mantiene como pendiente o bloqueada, con su causa y dependencia.
