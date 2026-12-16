# ADR-02 — Persistencia políglota y arquitectura de datos portable

| Campo | Valor |
|---|---|
| **Estado** | Aceptado; implementación y verificación pendientes |
| **Área** | Infraestructura y datos |
| **Patrón** | Polyglot Persistence |
| **Relacionados** | ADR-16, ADR-17, ADR-19 |

### Aceptación

El 14 de diciembre de 2026 se acepta esta decisión por instrucción del usuario de resolver dominios, persistencia y marts dando prioridad al registro ADR. La aceptación fija el diseño y requiere implementar y verificar su migración. Los productos de las tablas de alternativas siguen siendo opciones técnicas.

### Contexto

UrbanMove genera datos transaccionales, telemetría de vehículos, eventos históricos e información analítica con necesidades diferentes.

### Decisión

Seleccionar tecnologías de almacenamiento según las características de los datos, evitando que un producto propietario sea un requisito arquitectónico. Emplear, cuando proceda, formatos abiertos como Apache Parquet, JSON y Apache Iceberg para facilitar la portabilidad analítica.

### Implementaciones posibles

| Necesidad | AWS inicial | Alternativa independiente |
|---|---|---|
| Datos transaccionales | RDS PostgreSQL | PostgreSQL |
| Telemetría | DynamoDB | TimescaleDB o MongoDB |
| Data Lake | S3 | MinIO o Ceph |
| Procesamiento analítico | Glue | Spark o dbt |
| Consultas analíticas | Athena | Trino o DuckDB |
| Data Marts | PostgreSQL o motor analítico | PostgreSQL o ClickHouse |

La tabla reúne opciones técnicas. Para los primeros destinos Docker/AWS, el [ADR-06 aceptado](ADR-06-infraestructura-como-codigo-modular.md) fija la selección de recursos que materializa esta decisión. DynamoDB y otros productos no seleccionados no sustituyen automáticamente los adaptadores actuales; requieren decisión y verificación de sus garantías.

Se adoptan tres Data Marts de **Movilidad**, **Economía** y **Mantenimiento**. Los siete conjuntos de indicadores de la planificación previa se distribuyen entre ellos según la [guía analítica](../analitica.md).

El Data Lake conserva raw/, trusted/ y curated/. Los marts se derivan de curated/ y pueden servirse desde PostgreSQL o un motor analítico sustituible. Analítica es propietaria de sus almacenes de consulta, alimentados por eventos y transformaciones. Las consultas analíticas usan datos derivados y conservan el aislamiento de las bases operacionales.

PostgreSQL es la base transaccional de referencia. Telemetría y cargas especializadas pueden usar otros motores según sus consultas y garantías. El aislamiento del ADR-17 se aplica a todos los motores. La elección del producto se documentará al implementar el adaptador y deberá preservar contratos, exportación y restauración.

### Justificación

La persistencia políglota adapta el almacenamiento a cada carga y separa el procesamiento transaccional del analítico.

### Alternativas consideradas

Una única tecnología para todas las necesidades y almacenamiento exclusivamente en formatos propietarios.

### Consecuencias

Mayor complejidad de gestión, migración y sincronización. Sustituir DynamoDB por otra base no es automático: deben preservarse garantías de consistencia, consultas y transacciones.

### Criterio de aceptación

Exportar e importar los datos en otro entorno preservando integridad y operaciones definidas en los contratos de persistencia.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).

## Implementación local del 14 de diciembre de 2026

Se selecciona MongoDB para las mediciones de Telemetría y PostgreSQL para los almacenes transaccionales y la consulta de los tres marts. S3 compatible conserva el lago. La selección materializa la persistencia políglota mediante adaptadores de almacenamiento. Los productos de la tabla siguen siendo alternativas para otros despliegues.

La implementación sirve snapshots conjuntos de Movilidad, Economía y Mantenimiento, derivados de eventos normalizados. La [guía de despliegue](../despliegue.md) documenta variables y servicios. La [migración](../migracion-dominios.md) conserva los almacenes previos.
