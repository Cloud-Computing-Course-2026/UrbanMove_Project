# ADR-06 — Infraestructura como código modular

| Campo | Valor |
|---|---|
| **Estado** | Aceptado; implementación y verificación pendientes |
| **Área** | Infraestructura |
| **Tecnología** | Terraform; destinos iniciales Docker local y AWS |
| **Relacionados** | ADR-01, ADR-02, ADR-03, ADR-04, ADR-05, ADR-07, ADR-09, ADR-12, ADR-17, ADR-18, ADR-19 |

### Aceptación y alcance

El 15 de diciembre de 2026 se acepta esta decisión por autorización expresa del usuario, tras revisar la infraestructura existente y aprobar la propuesta para Docker y AWS. La aceptación fija el diseño; no acredita que Terraform, los adaptadores pendientes o los criterios de aceptación estén implementados o verificados.

Los otros ADR conservan sus estados. Las elecciones de recursos de este documento se aceptan para el alcance de infraestructura; no ratifican automáticamente las propuestas completas sobre contratos, seguridad, observabilidad, resiliencia o descubrimiento. RTO de cuatro horas y RPO de una hora siguen siendo objetivos propuestos del ADR-12, sujetos a ratificación y medición.

### Contexto

El [ADR-26](ADR-26-gestion-y-estimacion-de-costes-cloud.md) desarrolla la estimación de costes, la revisión de presupuesto y el seguimiento del gasto de las configuraciones de este ADR.

La infraestructura debe poder reproducirse, versionarse y sustituirse sin configuraciones manuales no documentadas. UrbanMove tiene trece dominios, persistencia políglota y tres marts conforme a ADR-01/02/17. AWS es el primer destino cloud y ADR-19 exige probar portabilidad sin cambiar las capas de dominio y aplicación.

La implementación actual utiliza Docker Compose, PostgreSQL, MongoDB, RabbitMQ y LocalStack. Existen imágenes, scripts de inicialización, consumidores y workflows de pruebas; todavía no hay módulos Terraform ni balanceador común. Notificaciones dispone de aplicación de arranque y esquema, pero requiere implementar consumidores y entregas. Algunas topologías RabbitMQ se declaran al arrancar los consumidores. Los volúmenes y datos existentes deben conservarse durante la transición.

### Decisión

Definir la infraestructura con Terraform mediante módulos específicos para Docker y AWS y configuraciones independientes para local, desarrollo AWS y producción AWS. Mantener contratos coherentes de entradas y salidas cuando las capacidades reales lo permitan. El dominio y la aplicación usarán puertos y configuración externa; los componentes propios de cada plataforma permanecerán en infraestructura y adaptadores.

Los destinos iniciales son Docker local y AWS. Azure y GCP quedan como extensiones futuras, sin obligación de implementarlos ni operar multicloud simultáneamente. Se promoverán las mismas imágenes OCI por versión y digest entre entornos compatibles, sin recompilar por proveedor.

### Recursos seleccionados por entorno

| Capacidad | Docker local | AWS |
|---|---|---|
| Ejecución continua | Contenedores de los trece servicios y consumidores permanentes, incluido analytics-worker | ECS Fargate para las mismas cargas |
| Red y descubrimiento | Redes separadas para entrada, aplicaciones y datos; DNS de Docker y nombres lógicos | VPC, subredes públicas y privadas, grupos de seguridad y ECS Service Connect |
| Balanceo HTTP | NGINX con enrutamiento y pruebas con dos réplicas de un servicio | Application Load Balancer, grupos de destino y comprobaciones de salud |
| TLS y DNS | Certificados de desarrollo y nombres locales configurables | ACM y DNS del dominio disponible; Route 53 cuando corresponda |
| Persistencia transaccional | PostgreSQL, con bases, roles y credenciales independientes por servicio | RDS PostgreSQL, con el mismo aislamiento lógico |
| Telemetría | MongoDB con volumen persistente y credenciales privadas de Telemetría | MongoDB en EC2 con EBS cifrado, copias, mantenimiento y restauración explícitos |
| Lago | LocalStack S3 con raw/, trusted/ y curated/ | S3 con las mismas capas y contratos de almacenamiento |
| Consulta analítica | PostgreSQL privado de Analítica para Movilidad, Economía y Mantenimiento | PostgreSQL privado de Analítica en RDS para los mismos tres marts |
| Mensajería | RabbitMQ, colas persistentes, exchanges y DLQ | Amazon MQ para RabbitMQ como primer transporte AWS |
| Notificaciones | Servicio Notificaciones y Mailpit para capturar correos de prueba | Servicio Notificaciones y adaptador Amazon SES para correo |
| Funciones puntuales | Planificador y adaptador RabbitMQ en Docker | AWS Lambda con EventBridge Scheduler o una cola de Amazon MQ para RabbitMQ |
| Observabilidad | OpenTelemetry Collector, Prometheus y Grafana; destinos locales configurables para logs y trazas | OpenTelemetry Collector, CloudWatch y X-Ray |
| Imágenes | Imágenes OCI versionadas y disponibles para el motor Docker | ECR, con imágenes identificadas por digest |
| Secretos e identidad | Secretos externos al repositorio y acceso local restringido | Secrets Manager, KMS y roles IAM diferenciados por carga |
| Persistencia física y copias | Volúmenes identificados por entorno, exportaciones y restauración verificable | EBS, copias de bases y objetos, cifrado y protección de recursos persistentes |

Puede compartirse una instancia PostgreSQL física conservando bases, roles, permisos y migraciones exclusivos conforme al ADR-17. Analítica consulta sus proyecciones y snapshots; no se incorporan joins ni escrituras sobre bases operacionales ajenas. MongoDB conserva el motor actual: DynamoDB y otras alternativas de ADR-02 no quedan seleccionadas por este ADR.

Se mantiene RabbitMQ en el primer despliegue AWS para preservar el transporte existente mientras se verifican sus garantías. Amazon MQ requiere comprobar versiones, permisos, políticas y comportamiento de las colas; la compatibilidad no se da por probada. EventBridge/SQS conserva su condición de alternativa del ADR-03, pendiente de adaptador y pruebas. EventBridge Scheduler se utiliza para planificación de tareas, no como sustitución implícita del transporte de eventos de dominio.

Notificaciones gestiona destinatarios, plantillas, estados, reintentos y entregas. El broker transporta eventos; SES materializa el canal de correo. Otros canales requerirán adaptadores y recursos documentados. Mailpit permite comprobar el correo sin entregarlo a destinatarios reales. La entrega real en AWS requiere verificar remitentes y gestionar las restricciones o autorizaciones de SES.

### Ejecución híbrida de servicios y funciones

El 15 de diciembre de 2026 se incorpora AWS Lambda para tres trabajos puntuales. Los trece dominios mantienen su propiedad y sus servicios en ECS Fargate. El consumidor continuo de Analítica sigue procesando eventos y reconstruyendo los tres marts. Su handler alternativo SQS/Lambda queda fuera del despliegue inicial.

| Función | Disparador en Docker | Disparador en AWS | Efecto esperado |
|---|---|---|---|
| `reservation_expiry` | Planificador local | EventBridge Scheduler → Lambda | Solicitar a Reservas la caducidad de reservas vencidas. Reservas coordina la liberación con Flota. |
| `maintenance_detection` | Consumidor de una cola RabbitMQ propia | Cola de Amazon MQ → integración de origen de eventos de Lambda | Evaluar alertas como `VehicleBatteryLow` y solicitar una orden a Mantenimiento cuando proceda. |
| `relocation_proposal` | Planificador local | EventBridge Scheduler → Lambda | Consultar la proyección de demanda de Movilidad mediante la API de Analítica y proponer una recolocación a Flota. |

Cada función tendrá una imagen OCI compatible con Lambda y comprobada también en Docker, con el mismo digest y un adaptador de entrada configurable. Las reglas reciben datos normalizados y conservan la correlación. Los servicios destinatarios deduplican por evento o por ventana de ejecución y recurso, incluso tras perder una respuesta. Las funciones acceden a APIs privadas con autenticación y permisos propios. En AWS requieren una ruta y DNS privados accesibles desde sus subredes, independientes de los nombres exclusivos de Service Connect.

Terraform gestionará funciones, imágenes referenciadas por digest, roles, conectividad, referencias de secretos, programación, enlace a la cola, límites y alarmas. Antes de activar el enlace, el componente dueño de la suscripción declarará su topología mediante inicialización idempotente. Solo un adaptador por función y entorno estará activo. Las frecuencias y los límites de ejecución y concurrencia se parametrizarán tras verificar cuotas y contratos.

Separar los fallos de entrega del planificador de los errores al ejecutar la función. Propagar los fallos transitorios al adaptador para que active la recuperación. Ante reentregas de RabbitMQ, admitir la repetición del lote completo y aislar los mensajes inválidos de forma duradera antes de confirmar su procesamiento. Registrar y probar la recuperación de fallos agotados por cada disparador.

### Capacidad y disponibilidad

| Configuración | Criterio |
|---|---|
| local | Capacidad mínima configurable y pruebas de balanceo con dos réplicas. Un único equipo no acredita alta disponibilidad frente a su pérdida. |
| aws-dev | Capacidad reducida y recursos dimensionados para desarrollo, sin prometer alta disponibilidad. |
| aws-prod | Servicios replicados en distintas zonas, RDS Multi-AZ, clúster RabbitMQ y MongoDB con tres miembros repartidos entre zonas. Dimensionamiento y costes revisados antes del despliegue. |

La distribución concreta de subredes debe satisfacer los requisitos de cada recurso, incluidos los tres nodos en zonas distintas del clúster Amazon MQ y de la configuración MongoDB de producción. Las comprobaciones de salud, sustitución de instancias y balanceo se prueban conjuntamente con las defensas de la aplicación. La redundancia no sustituye a las copias ni acredita por sí sola el cumplimiento de RTO/RPO.

### Organización de módulos y configuraciones

La siguiente estructura es objetivo documental; no representa directorios o módulos ya implementados. El [ADR-23](ADR-23-estructura-del-repositorio.md) la ubica en `applications/infrastructure/` y añade GHCR como registro de desarrollo; ECR sigue siendo el de AWS:

```text
infrastructure/
├── bootstrap/
├── modules/
│   ├── docker/
│   │   ├── networking/
│   │   ├── compute/
│   │   ├── ingress/
│   │   ├── database/
│   │   ├── messaging/
│   │   ├── storage/
│   │   ├── notifications/
│   │   ├── scheduling/
│   │   ├── observability/
│   │   └── security/
│   └── aws/
│   │   ├── compute/
│   │   ├── networking/
│   │   ├── ingress/
│   │   ├── database/
│   │   ├── messaging/
│   │   ├── storage/
│   │   ├── notifications/
│   │   ├── scheduling/
│   │   ├── observability/
│   │   └── security/
├── environments/
│   ├── local/
│   ├── aws-dev/
│   └── aws-prod/
└── contracts/
```

Los módulos tendrán entradas y salidas documentadas para nombres lógicos, endpoints, puertos, referencias de secretos, identidad de cargas, almacenamiento y comprobaciones de salud. No expondrán secretos como salidas públicas. Se fijarán versiones compatibles de Terraform, proveedores e imágenes y se versionará el fichero de bloqueo de dependencias. Los tamaños, réplicas, retenciones, copias y límites se configurarán por entorno.

Los estados se separarán por entorno y ciclo de vida: bootstrap, recursos persistentes y aplicaciones. Esta separación debe permitir actualizar o retirar aplicaciones sin eliminar sus almacenes. No se utilizará un único estado compartido entre desarrollo y producción.

### Estado, secretos y permisos

- **AWS:** backend S3 dedicado, cifrado, versionado, bloqueo de estado mediante S3, acceso mínimo y registro de accesos. El bootstrap crea o incorpora explícitamente los recursos necesarios para alojar el estado, documentando la migración inicial del estado y evitando su dependencia circular. El backend se protege frente a la destrucción ordinaria de un entorno.
- **Local:** estado con acceso restringido, bloqueo y almacenamiento en una ubicación protegida fuera de Git y de carpetas sincronizadas. No se exige una cuenta cloud para ejecutar el entorno local.
- **Información sensible:** estados, planes y sus copias se tratan como secretos potenciales. Marcar un dato como sensible no garantiza excluirlo del estado. Se minimizará la persistencia de valores secretos y se protegerán los que deban almacenarse; tampoco se publicarán planes con secretos en artefactos abiertos o logs.
- **Cargas:** secretos externos al código y a las imágenes; identidades y permisos diferenciados. En AWS se preferirán roles de carga y credenciales temporales para CI mediante OIDC. Las credenciales de inicialización no se reutilizarán como credenciales ordinarias de los servicios.
- **Exposición:** bases, broker e interfaces administrativas y de gestión permanecen privados. Solo se publicarán las APIs expresamente seleccionadas, con autorización y TLS adecuados al entorno. La existencia de un balanceador no autoriza a publicar operaciones internas aún sin protección.

### Propiedad de la configuración y ciclo de vida

| Responsable | Alcance |
|---|---|
| Terraform | Redes, cómputo, balanceador, almacenes, broker, permisos, referencias de secretos, observabilidad y definición de trabajos de inicialización y planificación |
| Inicialización versionada e idempotente | Creación controlada de bases, roles y configuración inicial, con credenciales limitadas a esa tarea |
| Flyway de cada servicio | Migraciones del esquema propio, una vez disponible su base; su historial permanece privado del servicio |
| Consumidor o componente dueño de la topología | Declaración versionada e idempotente de sus exchanges, colas, bindings y DLQ al arrancar, con permisos limitados |
| Servicio Notificaciones | Estado e idempotencia de entregas y adaptadores de canal; sin asumir garantías de entrega exactamente una vez del proveedor |
| Adaptadores de las funciones | Normalizar entradas, propagar fallos y correlación, y llamar a las APIs de los dominios responsables sin acceder a sus bases. |

Cada recurso tendrá un único propietario de su ciclo de vida. Terraform no administrará simultáneamente colas o tablas que pertenezcan a consumidores o migraciones. Los trabajos de inicialización deberán ejecutarse en orden, acreditar finalización y permitir reintentos; no dependerán de cambios manuales no documentados.

Los nombres de contenedores, redes y volúmenes incorporarán el entorno o identificador de instalación para evitar colisiones. Las rutas de configuración y los puertos publicados no impedirán probar varias réplicas.

Compose se conserva durante la transición. Un recurso existente solo pasa a Terraform mediante importación verificada o migración explícita. Los volúmenes previos no se recrearán para forzar la adopción. Se seguirán la [guía de migración](../migracion-dominios.md) y pruebas de conservación de datos.

Los recursos persistentes tendrán protección frente a destrucción accidental, permisos restrictivos y copias verificadas. La retirada de aplicaciones y la destrucción de datos serán operaciones diferenciadas. Cualquier eliminación deliberada de datos requerirá un procedimiento explícito, revisión de impacto y la autorización correspondiente; las protecciones declarativas no sustituyen a las copias.

### Automatización y prerrequisitos

El flujo de cambios usará rama y PR, validación de formato y configuración, revisión del plan Terraform, aplicación controlada y comprobaciones posteriores. Producción requerirá aprobación explícita. Se conservará trazabilidad entre revisión, imagen, plan, entorno y resultado. Los comandos de construcción y pruebas seguirán siendo ejecutables fuera de GitHub Actions.

Antes de implementar y desplegar se comprobarán permisos, cuotas, servicios disponibles y restricciones de la cuenta AWS, incluidas las de AWS Academy si corresponde. Se documentarán región, dominio, validación de certificados y remitentes, acceso de producción a SES cuando sea necesario y presupuesto por configuración. Las autorizaciones externas son prerrequisitos documentados; no se declararán automáticamente satisfechas por Terraform. Una limitación que impida la selección aprobada deberá registrarse y resolverse explícitamente antes de sustituir recursos o degradar las garantías.

### Justificación

Facilita reproducibilidad, auditoría de cambios y automatización. Conserva los motores, contratos y adaptadores existentes como punto de partida, limita las dependencias de proveedor a componentes sustituibles y hace explícitos los recursos necesarios para probar balanceo, mensajería, notificaciones y recuperación.

### Alternativas consideradas

Se consideran aprovisionamiento manual, uso exclusivo de CloudFormation y mantenimiento de Compose como única descripción de infraestructura. Se descartan como solución común para los dos destinos porque no satisfacen el alcance acordado de Terraform por entorno.

EKS/Kubernetes, un transporte inicial EventBridge/SQS, sustitución inmediata de MongoDB y despliegue multicloud simultáneo quedan fuera de esta selección inicial. Sus posibles ventajas no eximen de documentar y probar una futura sustitución.

### Consecuencias

Cada proveedor requiere código y configuración específicos. Terraform no transforma automáticamente una infraestructura AWS en Docker, Azure o GCP, ni la similitud de interfaces acredita equivalencia de garantías.

Se añade trabajo de mantenimiento de módulos, migraciones, parches, permisos, copias y pruebas. MongoDB en EC2 requiere operación propia; Amazon MQ, balanceadores, RDS y las configuraciones redundantes tienen costes que deben revisarse. El perfil local no reproduce los dominios de fallo de AWS. La aceptación de esta decisión no acredita capacidad operativa ni disponibilidad medida.

### Criterios de aceptación y evidencia pendiente

Todas las comprobaciones siguientes están pendientes. Cada ejecución registrará revisión, versiones, imágenes, entorno, datos, resultado y evidencia. Los casos que dependan de funcionalidades todavía incompletas se marcarán bloqueados o pendientes, nunca superados por el mero arranque de infraestructura.

| ID | Comprobación exigida |
|---|---|
| INF-01 | Aprovisionar desde cero local y AWS con sus prerrequisitos documentados, sin cambios manuales no documentados. |
| INF-02 | Repetir la aplicación de la misma configuración sin cambios inesperados; validar bloqueo de estado y detección de modificaciones externas antes de aplicar. |
| INF-03 | Ejecutar las mismas imágenes OCI y casos de aceptación en ambos destinos sin modificar dominio ni aplicación. Para las tres funciones, registrar digest, disparador, adaptador, correlación y efecto persistido por el dominio destinatario. |
| INF-04 | Balancear tráfico entre dos réplicas, retirar una no saludable y recuperar el servicio; verificar DNS lógico, TLS y que el cambio de instancia no exige modificar consumidores. |
| INF-05 | Denegar accesos de un servicio a bases y recursos ajenos y comprobar que bases, broker e interfaces de administración no están expuestos públicamente. |
| INF-06 | Probar caída y recuperación de broker y consumidor, mensajes persistentes, reentregas, reintentos, DLQ y ausencia de efectos de negocio duplicados bajo el contrato. Repetir invocaciones programadas y lotes de mantenimiento, comprobar el aislamiento de mensajes inválidos y recuperar fallos de entrega y de ejecución. |
| INF-07 | Capturar correo en local y verificar el adaptador SES en AWS con destinatarios autorizados; probar recuperación de entregas fallidas y tratamiento de resultados ambiguos conforme al contrato de Notificaciones. |
| INF-08 | Restaurar PostgreSQL, MongoDB y objetos del lago; comprobar integridad, aislamiento y reconstrucción coherente de los tres marts. Registrar RTO/RPO medidos sin dar por aceptados los objetivos aún propuestos del ADR-12. |
| INF-09 | Correlacionar una operación en logs, métricas y trazas en ambos destinos y comprobar las alarmas seleccionadas, sin incluir secretos ni datos sensibles. |
| INF-10 | Destruir un entorno desechable y comprobar que la retirada ordinaria de aplicaciones no elimina recursos persistentes ni el backend protegido; verificar la restauración de las copias. |
| INF-11 | Migrar o importar una instalación Compose de prueba conservando datos y permisos, sin propiedad simultánea de recursos por ambos gestores. |
| INF-12 | Ejecutar validación y revisión del plan mediante PR y comprobar la separación de credenciales, estados y autorizaciones de despliegue, incluida la aprobación de producción. |

### Estado de implementación

La infraestructura actual sigue descrita en la [guía de despliegue](../despliegue.md): Compose y sus scripts permanecen operativos. Terraform para Docker y AWS, el balanceador común, el despliegue AWS, las tres integraciones Lambda y sus adaptadores locales, los adaptadores de correo y la validación completa de disponibilidad y portabilidad siguen pendientes. Los workflows existentes de compilación y pruebas no equivalen a un pipeline Terraform ya implementado.

### Referencias técnicas

- [Programación de Lambda con EventBridge Scheduler](https://docs.aws.amazon.com/lambda/latest/dg/with-eventbridge-scheduler.html).
- [Integración de Lambda con Amazon MQ](https://docs.aws.amazon.com/lambda/latest/dg/with-mq.html).

- [Balanceo de servicios ECS](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-load-balancing.html).
- [Descubrimiento mediante ECS Service Connect](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-connect.html).
- [Despliegues Amazon MQ para RabbitMQ](https://docs.aws.amazon.com/amazon-mq/latest/developer-guide/rabbitmq-broker-architecture.html).
- [Replicación MongoDB](https://www.mongodb.com/docs/manual/replication/).
- [Prerrequisitos de envío Amazon SES](https://docs.aws.amazon.com/ses/latest/dg/request-production-access.html).
- [Backend S3 y bloqueo de Terraform](https://developer.hashicorp.com/terraform/language/backend/s3).
- [Información sensible en Terraform](https://developer.hashicorp.com/terraform/language/manage-sensitive-data).

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
