# Plan de Implementación y Reparto de Tareas

Actualizado el 17 de diciembre de 2026. El [registro ADR](adr/README.md) conserva el estado de cada decisión. Las entregas requieren evidencia de ejecución para darse por cerradas.

## Reparto y coordinación

Reparto acordado por el equipo el 19 de diciembre de 2026:

- **Persona A (Alba)**: App de usuarios, identidad, perfiles, historial, reservas y pruebas.
- **Persona B (Néstor)**: App de mantenimiento, inventario, disponibilidad, incidencias, mantenimiento, recolocación, viajes y Lambdas.
- **Persona C (Alejandro)**: Data Lake, data marts, analítica operacional, notificaciones y dashboard.

Historial es un servicio propio según el [ADR-22](adr/ADR-22-historial-como-microservicio-independiente.md).

Infraestructura/DevOps es una responsabilidad transversal: módulos Terraform, redes, balanceo, estados, secretos, permisos y pipelines deben tener un coordinador identificado antes de empezar su implementación. Esa asignación individual está pendiente; este plan no atribuye una persona sin acuerdo del equipo. Las personas A, B y C aportarán contratos y requisitos de sus servicios y participarán en las pruebas funcionales. El responsable de cada entrega se registrará en su tarea o PR.

## Punto de partida

- CI (17 de diciembre de 2026). Preparados el wrapper raíz y los controles independientes de Java, Python y Compose. En una copia parcial se validaron los 13 POM con Maven 3.9.16 en caché, las ocho pruebas de los marts y la configuración de Compose. Quedan pendientes la descarga sin caché, el reactor completo con `clean verify`, las integraciones con PostgreSQL y RabbitMQ y la ejecución en GitHub Actions.

- El reactor agrega los trece dominios; existen aislamiento de datos, persistencia políglota y tres marts conforme a ADR-01/02/17. Las instalaciones anteriores mantienen la [migración de datos](migracion-dominios.md) como tarea propia.
- La [PR #21](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/pull/21) integró la primera versión de [Flota](../applications/services/fleet/README.md) en develop mediante `4213b6d`. La [evidencia de referencia](pruebas-y-demostracion.md#verificación-de-la-primera-entrega-de-flota) cubre el alta, consulta, asignación exclusiva y liberación idempotente.
- La cobertura de los servicios Java [se mide con JaCoCo](pruebas-y-demostracion.md#cobertura-de-las-pruebas) según ADR-24. Falta acordar los umbrales y activarlos.
- Reservas crea, confirma y cancela con Identidad y Flota; también caduca las vencidas cuando la llama `reservation_expiry`. Publica sus eventos en RabbitMQ: Historial los consume y el lago los guarda en `raw/`. Faltan programar esa función y que los marts cuenten las reservas. Viajes conserva su gateway demo; Historial ya muestra sus inicios y fines. La integración remota de movilidad requiere contratos, transiciones y recuperación persistente.
- Compose y sus scripts son el entorno implementado. Los módulos Terraform, el balanceador común y el despliegue AWS del ADR-06 están pendientes. Notificaciones dispone de arranque y esquema, sin entregas funcionales.
- La aceptación de ADR-06 cierra el diseño de infraestructura, no su implementación ni la aceptación de los otros ADR propuestos.

## Entregas y dependencias

Los recursos y las garantías se consultan en [ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#recursos-seleccionados-por-entorno). Los identificadores INF enlazan a sus [criterios canónicos](adr/ADR-06-infraestructura-como-codigo-modular.md#criterios-de-aceptación-y-evidencia-pendiente); no se redefinen aquí.

| Entrega | Trabajo previsto | Dependencias | Cierre y evidencia |
| --- | --- | --- | --- |
| E0. Consolidación inicial | Primera entrega de Flota integrada y documentación consolidada. | PR #21 fusionada. | Completada para este alcance. Cuatro workflows correctos en la revisión de la PR. |
| E1. Contratos y preparación de infraestructura | Priorizar los contratos de Flota y preparar en paralelo la infraestructura. Designar coordinación y contrastar el enunciado y la rúbrica previa. Definir interfaces, nombres, entornos, versiones e imágenes. Diseñar separación de estados, bootstrap, permisos, secretos, presupuesto y prerrequisitos AWS. Preparar la [estimación inicial de costes](#costes-de-infraestructura) antes de implementar Terraform y definir sus validaciones en PR. | ADR-06 aceptado; contratos actuales de servicios e inventario de recursos existentes. | Diseño ejecutable y trazable, requisitos y costes documentados, validación y revisión del plan previstas (INF-12). |
| E2. Terraform Docker local | Implementar bootstrap local y módulos de red, cómputo, balanceador NGINX/TLS, PostgreSQL, MongoDB, RabbitMQ, LocalStack, Mailpit y observabilidad; definir trabajos de inicialización, planificador y adaptador de cola para las funciones locales. Mantener topologías por consumidor y migraciones por servicio. | E1; imágenes existentes y configuración externa. | Creación desde cero, repetición sin cambios inesperados, aislamiento y balanceo local; probar importación o migración con copias desechables (INF-01/02/04/05/11). |
| E3. Movilidad integrada | Aplicar ADR-13 y ADR-14. Implementar Reservas, ampliar la exclusión, migrar identificadores e integrar Flota y Viajes con recuperación persistente. Mantener el gateway demo. | Núcleo de Flota verificado. Concretar mecanismos de ADR-03 y ADR-08, aún propuestos. | Probar carrera entre caducidad e inicio, transferencia de control, liberación tardía y acuses ambiguos con servicios reales. Conservar ADR-20 y ADR-21. |
| E4. Eventos, notificaciones y funciones | Completar Notificaciones, Mailpit/SES, reintentos, DLQ y resultados ambiguos. Integrar las tres funciones en Docker y ampliar los eventos de los marts. | E2 y contratos de cada función. E3 para caducidad. Telemetría y Mantenimiento para alertas. Analítica y Flota para recolocación. | Comprobar correo local, recuperación de consumidores y efectos idempotentes de cada función (INF-03/06/07). |
| E5. Terraform AWS desarrollo | Implementar backend S3 protegido y módulos AWS del inventario de ADR-06: red, ECS/ECR/ALB, descubrimiento, datos, mensajería, correo, Lambda, EventBridge Scheduler, enlace de Amazon MQ con Lambda, observabilidad y seguridad. Aprovisionar aws-dev y promover los mismos digests de imágenes. | E1/E2; permisos, cuotas, presupuesto, certificados y remitentes verificados. E3/E4 para los casos funcionales completos. | Aprovisionamiento repetible y aplicación revisada mediante PR; aislamiento, correo autorizado y pruebas de los tres disparadores y comparación con Docker (INF-01/02/03/04/05/06/07/09/12). |
| E6. Configuración de producción | Parametrizar redundancia, réplicas, zonas, copias, retenciones, protección de datos y alertas según ADR-06. Preparar procedimientos de operación, actualización y destrucción diferenciada. | E5 validada; dimensionamiento y costes revisados; requisitos pendientes de ADR-09/12 concretados. | Configuración revisada y pruebas de fallos/restauración en un entorno autorizado. Producción solo se aplica con aprobación explícita; configuración escrita no equivale a disponibilidad verificada. |
| E7. Portabilidad y recuperación | Completar la matriz de evidencias, probar restauraciones de PostgreSQL/MongoDB/lago, reconstruir marts y medir RTO/RPO. Verificar retirada de aplicaciones, protección de almacenes y aislamiento de estados. | E2/E5 y funcionalidades bajo prueba disponibles; E6 para garantías específicas de producción. | INF-01 a INF-12 con resultados por entorno; los casos no ejecutados o bloqueados quedan pendientes. ADR-19 exige comportamiento equivalente sin cambiar dominio ni aplicación. |

## Costes de infraestructura

El [ADR-26](adr/ADR-26-gestion-y-estimacion-de-costes-cloud.md), aceptado el 28 de diciembre de 2026, desarrolla la revisión de presupuesto exigida por ADR-06. El equipo debe acordar el reparto y los umbrales. Las tareas de costes se coordinan con los pilotos [Docker #31](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/31) y [AWS #32](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/32).

| Fase | Entrega pendiente |
| --- | --- |
| E1, antes de implementar Terraform | [FinOps-01 · #68](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/68) prepara la estimación inicial del piloto y del sistema completo por entorno y carga. |
| E2 y E5, antes de aplicar infraestructura | [FinOps-02 · #69](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/69) contrasta el inventario con Terraform y presenta diferencias y costes sin cubrir en CI. |
| E5 y E6, operación y revisión | [FinOps-03 · #70](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/70) define presupuestos y avisos y compara consumos observados con la estimación. |

## Piloto de Flota

**Núcleo F01–F08 cerrado en Docker.** El [cierre de F08](pruebas-y-demostracion.md#cierre-de-f08) acredita el piloto funcional. El siguiente paso de portabilidad es aprovisionar el entorno local con Terraform según ADR-06, identificar la imagen por digest y repetir la batería antes de promoverla a AWS. Estaciones sigue como segunda aplicación del patrón.

Los identificadores F remiten a los [criterios de cierre del servicio](../applications/services/fleet/README.md#criterios-de-cierre-de-flota). El orden de esta tabla indica qué abordar primero dentro de E1–E7. Cada fila tiene alcance parcial y requiere su propia evidencia.

**Estado de fase 1.** El 16 de diciembre de 2026 se aceptaron [ADR-13](adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md), [ADR-14](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) y [ADR-16](adr/ADR-16-arquitectura-hexagonal.md). La [especificación de Flota](../applications/services/fleet/docs/especificacion.md#aplicación-de-los-adr) distingue las reglas adoptadas de las propuestas de detalle. E1 sigue abierta por los contratos concretos, los controles de CI y la preparación de infraestructura.

| Antes de | Acuerdo y evidencia necesarios |
| --- | --- |
| F02–F03 | F02 integrado en la PR #43. F03 [verificado localmente](pruebas-y-demostracion.md#verificación-del-inventario-de-flota) con PostgreSQL 17. OpenAPI 1.2.0 conserva las seis operaciones anteriores. F03 integrado en la PR #46 con CI superada. El control de compatibilidad forma parte de F08. |
| F05–F06 | F05 implementado en [Flota](../applications/services/fleet/README.md#inmovilización-y-reincorporación) según ADR-14 y [verificado localmente](pruebas-y-demostracion.md#verificación-de-la-retirada-de-flota). Validar lectores y retirar los liberadores antiguos antes del despliegue. F06 implementado con [historial, Outbox y contratos v1](../applications/services/fleet/README.md#historial-y-eventos) y [pruebas locales](pruebas-y-demostracion.md#verificación-de-f06). Validar con Mantenimiento y Analítica los consumidores reales, la recuperación y la retención según ADR-13. |
| F07–F08 | [Autorización v2](../applications/services/fleet/README.md#acceso-protegido-de-f07) integrada en la PR #61. F08 cerrada tras las PR #55, #60, #62 y #63. Las [evidencias de cierre](pruebas-y-demostracion.md#cierre-de-f08) cubren contratos, métricas de duplicados, recuperación de RabbitMQ y balanceo con NGINX y TLS. Antes del despliegue, reconciliar titulares históricos y verificar el recorrido con clientes reales. |
| F09 | [Compras por lote](../applications/services/fleet/docs/acquisitions.md) integradas en la [PR #65](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/pull/65). [F09](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/64) y [US-04](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/10) cerradas. La [verificación de compras](pruebas-y-demostracion.md#verificación-de-f09) cubre el recibo, el inventario, el historial y el Outbox. Queda validar la ingesta con Analítica. |
| F10–F11 | Pendientes la exclusión durante traslados y la transferencia de control entre Reservas y Viajes con sus propietarios. |

| Orden y entrega | Trabajo prioritario | Condición para avanzar |
| --- | --- | --- |
| 1 · E1 | Persona B coordina la aplicación de los tres ADR con A para los consumidores y C para los eventos. Preparar infraestructura en paralelo. | Decisiones aceptadas. [Regresión y ArchUnit de Flota](pruebas-y-demostracion.md#verificación-de-la-primera-entrega-de-flota) superados en local. Contratos, permisos y regresión del núcleo cubiertos por F07 y F08. |
| 2 · E1/E2 | Conservar el catálogo, inventario y retirada técnica de F02, F03 y F05. Proteger F01 y F04 en cada cambio. Probar primero en Compose con PostgreSQL. | Inventario, concurrencia, bajas y mantenimiento superan F01–F05. |
| 3 · E2/E4 | Mantener la regresión de F06–F08 en CI y comprobar la autorización con clientes reales antes del despliegue. | Núcleo funcional cerrado según F01–F08. |
| 4 · E2 | Aprovisionar el subconjunto local del ADR-06 con Terraform. Ejecutar la [batería de portabilidad](pruebas-y-demostracion.md#piloto-de-flota) sobre la imagen candidata. | Evidencia Docker reproducible, datos conservados e imagen identificada por digest. |
| 5 · E5/E7 | Promover ese digest a aws-dev con prerrequisitos de E5. Repetir la batería y restaurar una copia. | Paridad demostrada para el núcleo. Registrar diferencias y resolver fallos antes de reutilizar el patrón. |
| 6 · E3/E4/E7 | Extender a Estaciones, completar F10 y F11 y verificar con los dominios reales. Repetir las pruebas de los incrementos en ambos destinos. | Cierre del dominio completo y evidencia de integración. |

La prueba limitada de E5 necesita la infraestructura de Flota y su consumidor, sin esperar al resto de funciones de E4. La entrega global de E5 mantiene las dependencias de la tabla general. Preparar los contratos de E3 en paralelo cuando no bloqueen al piloto. Antes de integrar movilidad, validar con los consumidores la traducción de identificadores y tipos y la continuidad de la exclusión definidas en la especificación.

La CI deberá compilar, comprobar contratos y límites del núcleo, probar con PostgreSQL, comprobar formato, inicializar sin backend y validar Terraform para ambos destinos y ejecutar integración Docker desechable. El aprovisionamiento AWS requiere revisar el plan, permisos y coste por separado.

## Piloto de Estaciones

Segundo caso de portabilidad, posterior a la comparación de Flota. Conservar el [contrato propuesto](../applications/services/stations/README.md#piloto-propuesto) y su [batería específica](pruebas-y-demostracion.md#piloto-de-estaciones). Reutilizar la infraestructura y los procedimientos verificados con Flota, manteniendo base, rol y migraciones propios. Solo se ha preparado la documentación.

## Trazabilidad de los criterios de infraestructura

La definición de cada criterio permanece únicamente en [ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#criterios-de-aceptación-y-evidencia-pendiente). Esta tabla asigna sus verificaciones a entregas; no registra pruebas ya ejecutadas.

| Criterio | Entregas que preparan o ejecutan la comprobación | Estado de verificación |
| --- | --- | --- |
| INF-01 | E2 local, E5 AWS; E7 consolida evidencia | Pendiente |
| INF-02 | E2 local, E5 AWS; E7 consolida evidencia | Pendiente |
| INF-03 | E5 y E7, con funcionalidades de E3/E4 disponibles | Pendiente |
| INF-04 | E2 local y E5 AWS; E6 para garantías específicas de producción | [Balanceo de Flota](contracts/balanceo-flota.md) verificado en CH-FLT-02 con NGINX y TLS temporal. Pendientes despliegue común, DNS y TLS por entorno y adaptador ALB. |
| INF-05 | E2 y E5, con permisos y pruebas negativas por servicio | Pendiente |
| INF-06 | E4 y E5 prueban reentregas, lotes y fallos de ejecución de las funciones. E7 contrasta ambos entornos. | Pendiente |
| INF-07 | E4 local y E5 AWS, con autorizaciones SES y adaptadores disponibles | Pendiente |
| INF-08 | E6 prepara procedimientos; E7 ejecuta restauraciones y mide resultados | Pendiente |
| INF-09 | E2 y E5 preparan destinos; E7 verifica la operación instrumentada | Pendiente |
| INF-10 | E2/E5 preparan protecciones; E7 prueba retirada y destrucción desechable | Pendiente |
| INF-11 | E2 verifica transición con datos de prueba; E7 conserva evidencia | Pendiente |
| INF-12 | E1 prepara el flujo; E2/E5 lo ejercitan y E6 comprueba aprobación de producción | Pendiente |

## Trabajo funcional adicional

Completar Monedero y Tarifas conforme a los contratos económicos que se ratifiquen, además de Geolocalización, Mantenimiento, Telemetría y Administración. Incorporar sus adaptadores y recursos a las configuraciones ya definidas, sin añadir dominios fuera de los trece aceptados. La planificación detallada de cada caso se hará mediante tareas con dueño, dependencias, contrato y pruebas de aceptación. Los objetivos de infraestructura no sustituyen esa entrega funcional.

## Dependencias arquitectónicas

El [registro ADR](adr/README.md) conserva los estados. ADR-01, 02, 06, 13, 14, 16, 17 y 19 rigen el piloto. ADR-20 y ADR-21 preservan las decisiones de Viajes. Siguen propuestos ADR-03 a ADR-05, ADR-07 a ADR-12, ADR-15 y ADR-18. Verificar por entrega la [compatibilidad, las transiciones y la dirección de las dependencias](pruebas-y-demostracion.md#verificación-de-contratos-estados-y-dependencias).

Las selecciones iniciales de recursos y transporte son las de ADR-06. Los catálogos de alternativas no cambian esa selección: EventBridge/SQS, DynamoDB, otros motores analíticos, otros orquestadores y otros clouds requieren decisión y pruebas antes de sustituir un recurso. Los RTO/RPO de ADR-12 siguen siendo objetivos propuestos; la redundancia o una copia creada no acreditan su cumplimiento.

E1 contrastará con el enunciado oficial los mínimos y evidencias de la [rúbrica previa](rubrica.md). La selección de Lambda ya está aceptada en el [modelo híbrido del ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones). E4 preparará la lógica y los adaptadores locales, E5 integrará los disparadores reales y E7 comparará los resultados. El cumplimiento académico requiere evidencia de ejecución.

## Reglas de ejecución y seguimiento

- Registrar por entrega su responsable, tarea/PR, revisión, configuración de entorno, imágenes, comprobaciones y evidencia. E0 consolidada. E1–E7 y los criterios del piloto siguen pendientes de cierre.
- Conservar Compose y sus datos durante la transición. Terraform solo adopta recursos mediante importación verificada o migración explícita. No borrar volúmenes para simular una instalación nueva sobre datos existentes.
- Separar configuración de infraestructura, inicialización idempotente, migraciones Flyway y topologías propiedad de cada consumidor; evitar dos gestores sobre el mismo recurso.
- Separar estados y permisos de bootstrap, datos y aplicaciones por entorno. Excluir estados, planes sensibles y secretos de Git y de artefactos abiertos.
- Tratar validación de dominio, certificados y remitentes, restricciones de la cuenta y autorizaciones SES como prerrequisitos documentados; no asumir que Terraform los resuelve automáticamente.
- Revisar los planes Terraform en PR y controlar su aplicación por entorno.
- Aplicar la [guía de pruebas](pruebas-y-demostracion.md). Una funcionalidad o prueba pendiente se mantiene como pendiente o bloqueada, con su causa y dependencia.
