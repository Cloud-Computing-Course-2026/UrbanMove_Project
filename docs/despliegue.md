# Despliegue

## Construcción

JDK 21 permite construir los 14 módulos del reactor. Usuarios conserva release 17 y Alquileres release 21. Los módulos nuevos y Reservas usan nivel 17.

~~~powershell
cd applications
./mvnw.cmd -B -ntp verify
~~~

## Entorno común

Preparar .env desde .env.example y configurar JWT_SECRET. Ejecutar docker compose up --build -d.

El entorno usa PostgreSQL 16, RabbitMQ, MongoDB 7 y S3/SQS de LocalStack. Arrancan identity-service (Usuarios, 8100), reservations-service (8106), telemetry-service (8105), analytics-service (8114) y analytics-worker. El perfil domains activa los otros nueve dominios relacionales, entre ellos history-service (8111). rentals-demo incorpora Alquileres en 8107 con su adaptador demo.

La clave identity-service y su alias DNS users-service conservan compatibilidad con los comandos anteriores. compose.rides.yaml conserva la demo independiente de Viajes en 8082 y sus volúmenes.

## Bases y variables

El bootstrap crea 13 bases relacionales y sus roles. La de Historial requiere HISTORY_DB_PASSWORD; si falta, se omite con un aviso. Cada aplicación usa DB_URL/DB_USER/DB_PASSWORD, excepto Reservas que conserva SPRING_DATASOURCE_*. Cada contraseña se configura mediante DOMAIN_DB_PASSWORD según .env.example. Telemetría usa MONGODB_HOST/MONGODB_USER/MONGODB_PASSWORD y su usuario propio.

Los volúmenes existentes requieren seguir la [guía de migración](migracion-dominios.md). La inicialización automática de Docker solo se ejecuta en volúmenes nuevos.

DATA_LAKE_BUCKET=urbanmove-lake y S3_ENDPOINT_URL seleccionan el lago. analytics-worker recibe eventos de una cola propia, valida identidad, conserva raw, normaliza trusted y activa los tres marts mediante ANALYTICS_DSN. Las credenciales de analítica solo permiten acceso a su base.

## Portabilidad y recuperación

ADR-19 exige probar los mismos casos con otros adaptadores. La lógica analítica se ejecuta localmente con DATA_LAKE_DIRECTORY y FileStore. El [ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md), aceptado el 15 de diciembre de 2026, fija Terraform para Docker local y AWS. Su implementación, OIDC y las pruebas de recuperación siguen pendientes. Los RTO/RPO del ADR-12 son objetivos propuestos, no garantías verificadas.

## Objetivo Terraform aceptado y pendiente

El [inventario canónico del ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#recursos-seleccionados-por-entorno) define recursos y configuraciones local, aws-dev y aws-prod. El [plan de implementación](plan-implementacion.md) organiza las entregas E0 a E7; los criterios INF-01 a INF-12 se mantienen en el ADR.

El [modelo híbrido del ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones) requiere imágenes de función compatibles con ambos entornos. Antes de activar la programación o la suscripción a Amazon MQ, verificar permisos de invocación, conectividad privada con las APIs, existencia de la cola y recuperación ante fallos. El Compose actual no activa estas tres integraciones.

Los comandos anteriores siguen ejecutando Compose. No existe todavía un procedimiento Terraform ejecutable. La transición conservará volúmenes y datos mediante importación verificada o migración explícita, con estados y permisos separados por entorno y ciclo de vida. La inicialización, Flyway y las topologías de consumidores conservan las responsabilidades fijadas en el ADR.

### Aislamiento y promoción del piloto

El objetivo es operar Docker y AWS de forma autónoma, con redes, datos, identidades, secretos y estados independientes. No se prevé tráfico ni replicación automática entre destinos. El perfil local debe funcionar sin credenciales AWS reales y usar únicamente los endpoints locales configurados para emulación. Se propone rechazar al arrancar configuraciones obligatorias incompletas o destinos cloud reales en ese perfil.

Construir una vez para la misma arquitectura de CPU y promover por digest OCI. Antes de aprovisionar, revisar contexto Docker o cuenta y región AWS, inventario, puertos, permisos y coste de red, balanceador, cómputo, datos, mensajería y registros. Los datos se trasladan mediante un [procedimiento explícito](migracion-dominios.md#traslado-entre-entornos).

## Matriz de sustitución tecnológica

Esta tabla conserva candidatos de los ADR para sustituciones futuras; no constituye la selección del despliegue inicial. Prevalece el inventario aceptado de ADR-06: en particular, mantiene MongoDB en EC2 para Telemetría y selecciona Amazon MQ para RabbitMQ. DynamoDB, EventBridge/SQS y otros productos no seleccionados requieren decisión, adaptadores y pruebas antes de sustituir recursos.

| Capacidad | Candidato AWS | Alternativa independiente |
|---|---|---|
| Ejecución de contenedores | ECS Fargate | Kubernetes / Docker |
| Registro OCI | ECR | Harbor / GHCR |
| Base relacional | RDS PostgreSQL | PostgreSQL |
| Telemetría | MongoDB en EC2 según ADR-06. DynamoDB como alternativa | MongoDB / TimescaleDB |
| Objetos | S3 | MinIO / Ceph |
| Data Lake | S3 | MinIO + Parquet |
| Transformaciones | Glue | Spark / dbt |
| Consultas analíticas | Athena | Trino / DuckDB |
| Mensajería | Amazon MQ para RabbitMQ según ADR-06. EventBridge + SQS como alternativa | RabbitMQ / Kafka |
| API Gateway | AWS API Gateway | Kong / APISIX |
| Identidad | Cognito | Keycloak |
| Descubrimiento | ECS Service Connect | Consul / DNS |
| Secretos | Secrets Manager | OpenBao / Vault |
| Cifrado y claves | KMS | OpenBao / HSM |
| Monitorización | CloudWatch | Prometheus / Grafana |
| Trazas | X-Ray | Jaeger |
| IoT | AWS IoT Core | Mosquitto / EMQX |
| Infraestructura como código | Terraform AWS Provider | Terraform con otros proveedores |

> Estas tecnologías no son necesariamente intercambiables sin adaptaciones. Deben verificarse contratos funcionales, garantías operativas y modelos de datos.
