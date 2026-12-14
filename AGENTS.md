# Contexto del proyecto UrbanMove

El [registro ADR](docs/adr/README.md) es la fuente de las decisiones arquitectónicas. El 14 de diciembre de 2026 se adoptan ADR-01, ADR-02 y ADR-17 para resolver dominios, persistencia y marts. ADR-19, ADR-20 y ADR-21 conservan su aceptación. Los demás ADR siguen propuestos.

## Dominios

Se adoptan 13 dominios conforme al ADR-01. Consultar el [catálogo](docs/arquitectura.md#catálogo-de-dominios) y la [correspondencia de migración](docs/propiedad-datos.md). services/ contiene los 13 módulos del reactor. users conserva Identidad y rentals conserva Viajes. Los datos existentes se migran según docs/migracion-dominios.md.

## Código y adaptadores

- services/ contiene backend Java con Maven. El reactor requiere JDK 21. Los módulos compatibles conservan nivel Java 17 y rentals usa Java 21.
- lambdas/ contiene procesamiento asíncrono y analítico Python. Boto3 pertenece a los adaptadores AWS.
- Mantener dominio y casos de uso independientes del proveedor mediante puertos, contratos y configuración externa.
- Priorizar idempotencia, recuperación persistente y pruebas de fallos.
- Crear código e infraestructura necesarios para el alcance solicitado.

## Datos

ADR-02 adopta persistencia políglota elegida por carga. PostgreSQL es referencia transaccional. Telemetría tiene MongoDB privado y Analítica combina S3 y PostgreSQL. Otros motores requieren adaptadores y verificación.

ADR-17 exige propiedad exclusiva de datos, migraciones y permisos por servicio. El acceso entre dominios usa APIs o eventos. Están prohibidos los joins directos y las escrituras sobre bases operacionales ajenas. Puede compartirse una instancia física con aislamiento lógico y credenciales independientes.

## Analítica

El lago conserva raw/, trusted/ y curated/ en almacenamiento de objetos portable, con S3 como destino AWS previsto. Se adoptan tres marts de Movilidad, Economía y Mantenimiento. Analítica los deriva de curated/ y puede servirlos mediante PostgreSQL o un motor analítico propio y sustituible. Las consultas usan proyecciones y conjuntos derivados dentro de su ámbito de propiedad.

## Integración e infraestructura

REST y eventos tienen contratos abiertos y versionados. RabbitMQ y SQS son transportes de referencia actuales, sujetos a las garantías del contrato. Los productos alternativos de los ADR requieren selección y pruebas. AWS es el primer destino cloud y la portabilidad requiere verificar el mismo comportamiento en dos entornos.

El Compose común utiliza PostgreSQL, MongoDB, RabbitMQ, LocalStack y el consumidor Python de Analítica. Consultar README.md y docs/despliegue.md para comandos y variables actuales. Las guías deben distinguir estado implementado, migración pendiente y objetivos de aceptación.
