# Arquitectura de UrbanMove

Revisión documental del 16 de diciembre de 2026. Prevalecen las decisiones aceptadas o aprobadas del [registro ADR](adr/README.md). Las propuestas del piloto quedan pendientes de ratificación donde amplían esas decisiones.

## Principio rector

UrbanMove se diseña para cambiar de proveedor mediante contratos abiertos, configuración externa y adaptadores sustituibles. AWS es el primer destino cloud previsto. Dominio y aplicación dependen de puertos propios y los SDK pertenecen a los adaptadores. La portabilidad requiere superar los mismos escenarios en dos entornos. Esa verificación sigue pendiente (ADR-16 y ADR-19).

## Principios generales

- Separación entre **dominio**, **aplicación**, **adaptadores de infraestructura** y **despliegue**.
- Contratos abiertos, definidos y versionados.
- Imágenes de contenedor compatibles con OCI.
- Configuración exteriorizada y secretos fuera del código.
- Persistencia, identidad, mensajería, IoT y observabilidad sustituibles mediante adaptadores.
- Pruebas ejecutables en local y en el entorno cloud.
- Migración documentada de datos e infraestructura, reconociendo las diferencias semánticas entre proveedores.

La arquitectura de negocio define reglas, invariantes y casos de uso. La arquitectura tecnológica define capacidades de persistencia, comunicación y ejecución. El despliegue concreta esas capacidades en cada proveedor. Los adaptadores y la configuración permiten cambiar infraestructura conservando los contratos del negocio.

## Contexto y dominios

Los tres clientes previstos son usuarios, mantenimiento y dashboard. El ADR-01 establece 13 dominios y el [ADR-22](adr/ADR-22-historial-como-microservicio-independiente.md) añade Historial como servicio propio. El repositorio contiene 14 módulos Maven. La planificación previa se ha integrado en las carpetas receptoras. La [propiedad de datos](propiedad-datos.md) recoge su correspondencia. Monedero, Tarifas y Administración disponen de módulo y esquema inicial. Sus casos de uso y la coordinación entre dominios requieren implementación.

### Catálogo de dominios

1. Usuarios
2. Flota
3. Estaciones
4. Reservas
5. Alquileres
6. Monedero
7. Tarifas
8. Mantenimiento
9. Telemetría e IoT
10. Geolocalización
11. Notificaciones
12. Analítica
13. Administración
14. Historial

Esta es la descomposición adoptada. Las bases previas pueden migrarse conservando las fuentes según la guía de migración.

## Diseño objetivo y transición

~~~mermaid
flowchart TB
    C["Usuarios · Mantenimiento · Dashboard"] --> API["REST / OpenAPI"]
    API --> APP["Aplicación y puertos"]
    APP --> D["Dominio e invariantes"]
    AD["Adaptadores de persistencia, identidad y mensajería"] --> APP
    AD --> DB["Datos privados por servicio"]
    AD --> BUS["Bus de eventos"]
    BUS --> F["Procesamiento asíncrono"]
    F --> LAKE["Lago raw / trusted / curated"]
    LAKE --> MART["Marts y consultas"]
~~~

Los servicios mantienen los límites de datos de ADR-17. [ADR-13](adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) fija los contratos y [ADR-16](adr/ADR-16-arquitectura-hexagonal.md) la dirección de las dependencias. La combinación de REST y eventos de ADR-03 y las sagas con Outbox e Inbox de ADR-08 siguen propuestas.

[ADR-14](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) fija la exclusión en Flota, el control del vencimiento en Reservas y la apertura y cierre en Viajes. La [guía de estados](estados.md) explica la migración. La liquidación de ADR-15 sigue propuesta. Viajes conserva la tarifa de ADR-20.

### Límites del piloto

[Flota](../applications/services/fleet/README.md#criterios-de-cierre-de-flota) es el [primer piloto de portabilidad](plan-implementacion.md#piloto-de-flota). La prueba sigue una asignación desde la petición autorizada hasta el efecto persistido en un consumidor, incluida la recuperación ante fallos. El núcleo se verifica antes de integrar los demás dominios.

[Estaciones](../applications/services/stations/README.md) será el segundo caso. Gestiona ubicación fija, capacidad y estado operativo. Puede proyectar recuentos de Flota, que conserva la autoridad exclusiva para asignar vehículos. Administración solicita los cambios mediante la API del propietario.

Las reglas y casos de uso deben ser independientes de Spring. En [Flota](../applications/services/fleet/README.md#arquitectura-y-pruebas-del-núcleo), el dominio decide las transiciones y la aplicación coordina las operaciones mediante un puerto de persistencia. La configuración de Spring conecta los puertos con HTTP, JDBC, mensajería, seguridad y SDK externos. Una caché de lectura como Valkey solo se evaluará si las mediciones lo justifican y se verifica la consulta a PostgreSQL durante una caída.

## Estado observado

| Componente | Alcance actual |
| --- | --- |
| Reservas | API para crear, consultar, confirmar y cancelar, con [Flota v3 y reconciliador](../applications/services/reservations/README.md#llamadas-a-flota). Incluye la [operación de caducidad](../applications/services/reservations/README.md#caducidad). Publica sus [eventos con outbox](../applications/services/reservations/README.md#publicación). Pendiente programar la función de caducidad. |
| Flota | API de alta, consulta individual, [catálogo paginado con filtros](../applications/services/fleet/README.md#catálogo-de-vehículos), [edición y baja lógica](../applications/services/fleet/README.md#edición-y-baja-lógica), [inmovilización y reincorporación](../applications/services/fleet/README.md#inmovilización-y-reincorporación), asignación exclusiva y liberación idempotente en PostgreSQL. Recuperación por identificador persistente, [historial por vehículo y Outbox con RabbitMQ](../applications/services/fleet/README.md#historial-y-eventos). [Núcleo F01–F08 verificado en Docker y CI](pruebas-y-demostracion.md#cierre-de-f08) con autorización v2 y balanceo NGINX de prueba. F09 incorpora [compras por lote](../applications/services/fleet/docs/acquisitions.md). Queda verificar la ingesta de compras con Analítica y la integración con Reservas y Viajes. |
| Identidad | Persistencia JDBC/Flyway, [JWT propios con emisor, audiencia y permisos](../applications/services/users/docs/contrato-token.md), tokens de servicio, sesiones y outbox. La federación OIDC del ADR-10 requiere integración y migración. |
| Viajes | Demo Java 21 con Maven Wrapper, H2/PostgreSQL, gateway demo y outbox RabbitMQ. Organización del ADR-21. Integración remota pendiente. |
| Estaciones | Arranque, salud y esquema PostgreSQL. [Contrato del piloto](../applications/services/stations/README.md#piloto-propuesto) pendiente. |
| Historial | Consumidores idempotentes de UserRegistered y de los [eventos de Reservas](../applications/services/history/README.md#eventos), y [API del historial propio](../applications/services/history/README.md). Viajes e historial de vehículo pendientes. |
| Otros servicios | Aplicaciones de arranque y migraciones propias. Operaciones de negocio pendientes. |
| Telemetría | API de mediciones idempotentes en MongoDB. MQTT y publicación de alertas pendientes. |
| Analítica | API de tres marts y consumidor RabbitMQ hacia S3 y PostgreSQL. |
| Infraestructura | Compose y scripts de inicialización implementados. Terraform para Docker y AWS, balanceo común y despliegue AWS seleccionados por ADR-06, pendientes de implementación y evidencia. |
| Clientes | Responsabilidades previstas. Su integración requiere evidencia funcional. |
| Funciones Python | Expiración HTTP, ingesta S3 y reconstrucción de tres marts. Mantenimiento y recolocación son esqueletos. |

El POM padre (`applications/pom.xml`) agrega los 14 módulos y requiere JDK 21. Los módulos compatibles conservan nivel Java 17 y rentals usa Java 21. La base actual de desarrollo mantiene Java/Maven y Python/Boto3. El reactor conserva los niveles Java de los servicios existentes y sus adaptadores se evolucionan por dominio.

## Infraestructura y contratos

Compose común declara los dominios, PostgreSQL 16, MongoDB 7, RabbitMQ y LocalStack S3/SQS. Viajes tiene Compose propio y publica HTTP en 8082. El bootstrap crea 12 bases PostgreSQL con roles exclusivos y Telemetría tiene MongoDB privado. Consultar [migración](migracion-dominios.md) para conservar almacenes anteriores.

ADR-01 adopta imágenes OCI y el [ADR-06 aceptado](adr/ADR-06-infraestructura-como-codigo-modular.md) fija módulos Terraform para Docker y AWS, configuraciones por entorno y los recursos de red, balanceo, datos, mensajería, notificaciones, seguridad y observabilidad. Ese ADR conserva el inventario canónico y sus criterios INF-01 a INF-12. El [plan](plan-implementacion.md) organiza las entregas; Terraform no está implementado.

El [modelo híbrido del ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones) separa los servicios y consumidores permanentes de las funciones puntuales. En AWS, ECS Fargate ejecutará los primeros y Lambda las segundas. Las funciones invocan contratos de los dominios existentes y se prueban en Docker con adaptadores locales.

ADR-02 adopta persistencia políglota y tres marts. Las alternativas no seleccionadas por ADR-06 siguen requiriendo decisión y pruebas. Las capas y marts se detallan en [analítica](analitica.md). MinIO sigue como alternativa; LocalStack es el emulador local seleccionado e implementado. El transporte implementado es RabbitMQ y la selección inicial AWS es Amazon MQ para RabbitMQ; EventBridge/SQS conserva su condición de alternativa del ADR-03.

Los [eventos](eventos.md) requieren una migración compatible a CloudEvents para los nuevos contratos según ADR-13. OIDC, MQTT, instrumentación, descubrimiento y recuperación conservan el alcance y estado de sus respectivos ADR.

La [guía de pruebas](pruebas-y-demostracion.md) recoge escenarios de aceptación. Esta revisión contrasta documentación con código. Las pruebas de portabilidad, sagas, restauración y flujos completos requieren ejecución y evidencias propias.
