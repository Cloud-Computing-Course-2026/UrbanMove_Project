# Contexto del proyecto UrbanMove

El [registro ADR](docs/adr/README.md) es la fuente de las decisiones arquitectónicas. El 14 de diciembre de 2026 se adoptan ADR-01, ADR-02 y ADR-17 para resolver dominios, persistencia y marts. El 15 de diciembre de 2026 se acepta ADR-06 para infraestructura Terraform en Docker local y AWS, con implementación y verificación pendientes. El 16 de diciembre se aceptan ADR-13, ADR-14 y ADR-16. El 20 de diciembre se acepta ADR-22, que hace de Historial un servicio propio. El 21 de diciembre se aceptan ADR-23, ADR-24 y ADR-25 sobre estructura del repositorio, pruebas y automatización. Las carpetas siguen ya el ADR-23; la cobertura, los scripts de automations/ y los escenarios de caos están pendientes. ADR-19, ADR-20 y ADR-21 conservan su aprobación o aceptación. Siguen propuestos ADR-03 a ADR-05, ADR-07 a ADR-12, ADR-15 y ADR-18.

## Forma de trabajo

- Antes de empezar cualquier tarea, sincronizar y situarse. Ejecutar `git fetch --all` y actualizar develop con `git pull --ff-only`, sin descartar cambios locales. En una rama ya publicada, integrar develop con `git merge`. Analizar los cambios recientes de otros miembros en los commits de develop, las ramas remotas y las PR abiertas (`gh pr list`), y avisar si alguno afecta a la tarea. Leer y respetar las [ADR](docs/adr/README.md) afectadas, distinguiendo las aceptadas de las propuestas. Revisar el kanban con `gh project item-list 1 --owner Cloud-Computing-Course-2026` y trabajar solo en tarjetas asignadas a quien hace el encargo. Si la tarea no tiene tarjeta o es de otra persona, detenerse y consultarlo. Si `gh` no está disponible, indicarlo antes de continuar.
- Antes de editar, revisar la rama, los cambios locales, las instrucciones del módulo y el [plan](docs/plan-implementacion.md). Contrastar la [arquitectura](docs/arquitectura.md) con los README, manifiestos, migraciones, contratos, pruebas y CI de la copia actual.
- Conservar el trabajo previo y ampliar los servicios existentes en cambios pequeños. Priorizar [Flota](applications/services/fleet/README.md#criterios-de-cierre-de-flota) como primer piloto. Verificar límites del núcleo, reintentos y recuperación con las [pruebas de Flota](docs/pruebas-y-demostracion.md#piloto-de-flota). Para el segundo caso, ampliar [Estaciones](applications/services/stations/README.md) en `applications/services/stations` y conservar sus [pruebas previstas](docs/pruebas-y-demostracion.md#piloto-de-estaciones).
- Definir contratos antes de implementar y probar compatibilidad según [ADR-13](docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md). Aplicar las transiciones de [ADR-14](docs/adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) y comprobar los límites de [ADR-16](docs/adr/ADR-16-arquitectura-hexagonal.md) desde el primer incremento. Conservar la demo y contratos actuales durante la migración.
- Comprobar contexto y destino antes de ejecutar scripts. Reservar las demos sin autenticación para pruebas aisladas. Los scripts externos con aplicación automática de Terraform y escrituras de prueba requieren revisión y un entorno desechable.
- Versionar los bloqueos de proveedores. Excluir secretos, planes y estados de Git y proteger los informes y trazas. Desplegar, borrar datos o publicar cambios requiere autorización específica.
- Actualizar los documentos afectados y el estado comprobado del plan. Revisar `git diff --check` y `git status`, incluidos ficheros nuevos. Informar en español de España de cambios, pruebas y bloqueos, distinguiendo ejecución local, integración con PostgreSQL y AWS.

## Dominios

Se adoptan 14 dominios: los 13 del ADR-01 y Historial, separado por el [ADR-22](docs/adr/ADR-22-historial-como-microservicio-independiente.md). Consultar el [catálogo](docs/arquitectura.md#catálogo-de-dominios) y la [correspondencia de migración](docs/propiedad-datos.md). applications/services/ contiene los 14 módulos del reactor. users conserva Identidad y rentals conserva Viajes. Los datos existentes se migran según docs/migracion-dominios.md.

## Código y adaptadores

- applications/services/ contiene backend Java con Maven. El reactor requiere JDK 21 y se ejecuta desde applications/. Los módulos compatibles conservan nivel Java 17 y rentals usa Java 21.
- applications/lambdas/ contiene procesamiento asíncrono y analítico Python. Boto3 pertenece a los adaptadores AWS.
- applications/infrastructure/ describe los recursos y automations/ contiene los pasos que los aplican. documents/ guarda las fuentes LaTeX; los PDF no se suben al repositorio.
- Mantener dominio y casos de uso independientes del proveedor mediante puertos, contratos y configuración externa.
- Priorizar idempotencia, recuperación persistente y pruebas de fallos.
- Crear código e infraestructura necesarios para el alcance solicitado.

## Datos

ADR-02 adopta persistencia políglota elegida por carga. PostgreSQL es referencia transaccional. Telemetría tiene MongoDB privado y Analítica combina S3 y PostgreSQL. Otros motores requieren adaptadores y verificación.

ADR-17 exige propiedad exclusiva de datos, migraciones y permisos por servicio. El acceso entre dominios usa APIs o eventos. Están prohibidos los joins directos y las escrituras sobre bases operacionales ajenas. Puede compartirse una instancia física con aislamiento lógico y credenciales independientes.

## Analítica

El lago conserva raw/, trusted/ y curated/ en almacenamiento de objetos portable, con S3 como destino AWS previsto. Se adoptan tres marts de Movilidad, Economía y Mantenimiento. Analítica los deriva de curated/ y puede servirlos mediante PostgreSQL o un motor analítico propio y sustituible. Las consultas usan proyecciones y conjuntos derivados dentro de su ámbito de propiedad.

## Integración e infraestructura

REST y eventos tienen contratos abiertos y versionados. RabbitMQ es el transporte implementado y ADR-06 selecciona Amazon MQ para RabbitMQ para el primer destino AWS; SQS sigue como alternativa pendiente de adaptador y pruebas del contrato. Los productos alternativos de los ADR requieren selección y pruebas. AWS es el primer destino cloud y la portabilidad requiere verificar el mismo comportamiento en dos entornos.

El Compose común utiliza PostgreSQL, MongoDB, RabbitMQ, LocalStack y el consumidor Python de Analítica. Consultar README.md y docs/despliegue.md para comandos y variables actuales. Las guías deben distinguir estado implementado, migración pendiente y objetivos de aceptación.

El [ADR-06](docs/adr/ADR-06-infraestructura-como-codigo-modular.md) es la fuente de la selección de recursos, módulos, estados, secretos, permisos, protección de datos y criterios INF-01 a INF-12. El [plan](docs/plan-implementacion.md) organiza su ejecución. Terraform para Docker y AWS sigue pendiente; Compose se conserva durante la transición y ningún volumen existente se recrea para forzar su adopción. Los RTO/RPO del ADR-12 siguen propuestos y pendientes de medición.

En AWS los servicios y consumidores permanentes se ejecutarán en ECS Fargate. Reservar Lambda para caducidad de reservas, detección de mantenimiento y propuestas de recolocación. Probar las mismas imágenes de función en Docker mediante adaptadores locales. La ingesta continua de Analítica conserva RabbitMQ.
