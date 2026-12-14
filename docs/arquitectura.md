# Arquitectura de UrbanMove

Revisión documental del 14 de diciembre de 2026. El [registro ADR](adr/README.md) establece la dirección del diseño. ADR-19 está aprobado, ADR-01, ADR-02 y ADR-17 están aceptados; los demás ADR entre ADR-03 y ADR-18 siguen propuestos, y ADR-20 y ADR-21 documentan decisiones implementadas en Viajes.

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

Los tres clientes previstos son usuarios, mantenimiento y dashboard. El ADR-01 establece 13 dominios. El repositorio contiene 13 módulos Maven. La planificación previa se ha integrado en las carpetas receptoras. La [propiedad de datos](propiedad-datos.md) recoge su correspondencia. Monedero, Tarifas y Administración disponen de módulo y esquema inicial. Sus casos de uso y la coordinación entre dominios requieren implementación.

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

Esta es la descomposición adoptada. Las bases previas pueden migrarse conservando las fuentes según la guía de migración.

## Diseño objetivo propuesto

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

Conforme al ADR-17, cada servicio posee sus datos y migraciones. Los demás acceden mediante APIs o eventos (ADR-17). REST y eventos se combinan según contratos y garantías (ADR-03). Las sagas coordinan operaciones distribuidas mediante transacciones locales, compensación y recuperación persistente (ADR-08). Outbox conserva cambio y evento en la misma transacción, con consumidores idempotentes.

El ADR-14 propone estados explícitos. Flota asume la asignación del recurso según ADR-01 y la tabla de propiedad. Reservas y Alquileres deben integrar esa autoridad con contratos y recuperación persistente. El ADR-15 propone retenciones y liquidación del monedero. Viajes conserva la tarifa al iniciar y calcula coste preliminar conforme al ADR-20.

## Estado observado

| Componente | Alcance actual |
| --- | --- |
| Reservas | Controlador esqueleto con respuestas 501. El SQL define tablas e índices parciales. Lógica de bloqueo y publicación pendientes. |
| Identidad | Persistencia JDBC/Flyway, JWT propios, sesiones y outbox. La federación OIDC del ADR-10 requiere integración y migración. |
| Viajes | Demo Java 21 con Maven Wrapper, H2/PostgreSQL, gateway demo y outbox RabbitMQ. Organización del ADR-21. Integración remota pendiente. |
| Otros servicios | Aplicaciones de arranque y migraciones propias. Operaciones de negocio pendientes. |
| Telemetría | API de mediciones idempotentes en MongoDB. MQTT y publicación de alertas pendientes. |
| Analítica | API de tres marts y consumidor RabbitMQ hacia S3 y PostgreSQL. |
| Clientes | Responsabilidades previstas. Su integración requiere evidencia funcional. |
| Funciones Python | Expiración HTTP, ingesta S3 y reconstrucción de tres marts. Mantenimiento y recolocación son esqueletos. |

El POM raíz agrega los 13 módulos y requiere JDK 21. Los módulos compatibles conservan nivel Java 17 y rentals usa Java 21. La base actual de desarrollo mantiene Java/Maven y Python/Boto3. El reactor conserva los niveles Java de los servicios existentes y sus adaptadores se evolucionan por dominio.

## Infraestructura y contratos

Compose común declara los dominios, PostgreSQL 16, MongoDB 7, RabbitMQ y LocalStack S3/SQS. Viajes tiene Compose propio y publica HTTP en 8082. El bootstrap crea 12 bases PostgreSQL con roles exclusivos y Telemetría tiene MongoDB privado. Consultar [migración](migracion-dominios.md) para conservar almacenes anteriores.

ADR-01 adopta imágenes OCI y ADR-06 propone módulos Terraform por proveedor. ADR-02 adopta persistencia políglota y tres marts. Sus productos alternativos son opciones de implementación. Las capas y marts se detallan en [analítica](analitica.md). MinIO es una alternativa propuesta. LocalStack es el emulador actual.

Los [eventos](eventos.md) y [estados](estados.md) documentan contratos actuales y modelos propuestos. CloudEvents, OIDC, MQTT, OpenTelemetry, descubrimiento y recuperación se introducirán conforme a ADR-05, 10, 11, 12, 13 y 18.

La [guía de pruebas](pruebas-y-demostracion.md) recoge escenarios de aceptación. Esta revisión contrasta documentación con código. Las pruebas de portabilidad, sagas, restauración y flujos completos requieren ejecución y evidencias propias.
