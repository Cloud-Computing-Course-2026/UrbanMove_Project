# Analítica, Data Lake y Data Marts

ADR-02 adopta persistencia según la carga, formatos abiertos y tres marts. ADR-17 asigna a Analítica la propiedad de sus datos derivados y almacenes de consulta. Véase el [registro ADR](adr/README.md).

## Capas

- raw/ conserva eventos originales para trazabilidad y reproceso.
- trusted/ contiene datos validados, normalizados y deduplicados.
- curated/ contiene hechos, dimensiones y agregados que alimentan los marts.

S3 es el destino AWS previsto. MinIO y Ceph son alternativas portables. Compose usa S3 en LocalStack. Parquet, JSON e Iceberg son opciones cuya adopción requiere verificar lectura y migración.

## Tres marts adoptados

| Mart | Indicadores y fuentes funcionales |
| --- | --- |
| Movilidad | Usuarios activos, reservas, cancelaciones, expiraciones, viajes, utilización de flota, balance de demanda y recolocaciones |
| Economía | Costes preliminares, tarifas aplicadas, recargas, retenciones, liquidaciones y conciliación |
| Mantenimiento | Incidencias, averías, batería, intervenciones, tiempos fuera de servicio y reincorporación |

Los conjuntos previos de Usuarios, Reservas, Viajes, Flota, Operaciones y Demanda se agrupan en Movilidad. Mantenimiento conserva sus indicadores técnicos. Economía añade la perspectiva monetaria y de liquidación.

ADR-20 aporta coste preliminar y tarifa conservada. Las liquidaciones reales requieren implementar Monedero conforme a las reglas propuestas del ADR-15.

## Almacenamiento y acceso

Los marts se derivan de curated/ y pueden servirse desde PostgreSQL o un motor analítico sustituible. El adaptador actual sirve los tres marts desde PostgreSQL privado de Analítica. Analítica posee ese almacenamiento y las transformaciones que lo alimentan mediante eventos y objetos del lago. Cada servicio conserva la exclusividad sobre su base operacional.

## Estado y aceptación

lake_ingestion valida los sobres actuales, preserva raw y registra trusted de forma idempotente. data_marts deduplica por source/eventId y reconstruye tres snapshots con activación PostgreSQL conjunta. Las versiones conservan sus objetos y manifest.

La aceptación exige reprocesar un conjunto conocido, comprobar duplicados y resultados, exportar/importar datos y contrastar las mismas consultas en dos entornos. La existencia de los dominios y marts en el diseño requiere implementación y evidencias para acreditar su funcionamiento.

## Indicadores disponibles

La implementación cuenta eventos y reservas, usuarios registrados, viajes finalizados y duración. Economía suma costes preliminares con Decimal por moneda. Mantenimiento cuenta alertas, retiradas y retornos. Los indicadores de liquidación requieren eventos de Monedero. Ocupación por zona, duración fuera de servicio y otros indicadores avanzados requieren completar sus proyecciones.
