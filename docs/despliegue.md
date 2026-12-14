# Despliegue

## Construcción

JDK 21 permite construir los 13 módulos del reactor. Usuarios conserva release 17 y Alquileres release 21. Los módulos nuevos y Reservas usan nivel 17.

~~~powershell
./services/users/mvnw.cmd -B -ntp verify
~~~

## Entorno común

Preparar .env desde .env.example y configurar JWT_SECRET. Ejecutar docker compose up --build -d.

El entorno usa PostgreSQL 16, RabbitMQ, MongoDB 7 y S3/SQS de LocalStack. Arrancan identity-service (Usuarios, 8100), reservations-service (8106), telemetry-service (8105), analytics-service (8114) y analytics-worker. El perfil domains activa los otros ocho dominios relacionales. rentals-demo incorpora Alquileres en 8107 con su adaptador demo.

La clave identity-service y su alias DNS users-service conservan compatibilidad con los comandos anteriores. compose.rides.yaml conserva la demo independiente de Viajes en 8082 y sus volúmenes.

## Bases y variables

El bootstrap crea 12 bases relacionales y sus roles. Cada aplicación usa DB_URL/DB_USER/DB_PASSWORD, excepto Reservas que conserva SPRING_DATASOURCE_*. Cada contraseña se configura mediante DOMAIN_DB_PASSWORD según .env.example. Telemetría usa MONGODB_HOST/MONGODB_USER/MONGODB_PASSWORD y su usuario propio.

Los volúmenes existentes requieren seguir la [guía de migración](migracion-dominios.md). La inicialización automática de Docker solo se ejecuta en volúmenes nuevos.

DATA_LAKE_BUCKET=urbanmove-lake y S3_ENDPOINT_URL seleccionan el lago. analytics-worker recibe eventos de una cola propia, valida identidad, conserva raw, normaliza trusted y activa los tres marts mediante ANALYTICS_DSN. Las credenciales de analítica solo permiten acceso a su base.

## Portabilidad y recuperación

ADR-19 exige probar los mismos casos con otros adaptadores. La lógica analítica se ejecuta localmente con DATA_LAKE_DIRECTORY y FileStore. Los módulos Terraform, OIDC y la recuperación con RTO/RPO del ADR-12 siguen pendientes.

## Matriz de sustitución tecnológica

Candidatos de implementación de los ADR. Su selección requiere ratificación y pruebas de compatibilidad.

| Capacidad | AWS inicial | Alternativa independiente |
|---|---|---|
| Ejecución de contenedores | ECS Fargate | Kubernetes / Docker |
| Registro OCI | ECR | Harbor / GHCR |
| Base relacional | RDS PostgreSQL | PostgreSQL |
| Telemetría | DynamoDB | TimescaleDB / MongoDB |
| Objetos | S3 | MinIO / Ceph |
| Data Lake | S3 | MinIO + Parquet |
| Transformaciones | Glue | Spark / dbt |
| Consultas analíticas | Athena | Trino / DuckDB |
| Mensajería | EventBridge + SQS | Kafka / RabbitMQ |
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
