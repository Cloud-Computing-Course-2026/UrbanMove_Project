# Migración de dominios y datos

## Código

Identidad se ubica en applications/services/users y Viajes en applications/services/rentals. Sus paquetes, contratos, nombres de eventos y migraciones existentes se conservan. Perfiles tiene migración V4 en Usuarios. Historial es un servicio propio según el [ADR-22](adr/ADR-22-historial-como-microservicio-independiente.md): la tabla `user_history_events` que creó esa V4 se eliminará de Usuarios con una migración nueva. Las guías previas se conservan bajo docs/ del dominio receptor. La planificación compartida se ubica en libs/shared.

Flota incorpora inventario, disponibilidad, adquisiciones y recolocación. Mantenimiento incorpora incidencias. Estaciones y Geolocalización tienen esquemas propios. Monedero, Tarifas y Administración tienen migraciones iniciales. Sus operaciones de negocio requieren implementación adicional.

## Bases existentes

applications/infrastructure/init.sql crea 13 bases PostgreSQL canónicas con un rol por dominio. La de Historial solo se crea si HISTORY_DB_PASSWORD tiene valor. Telemetría usa urbanmove_telemetry en MongoDB. En volúmenes nuevos el bootstrap provisiona permisos. Cada aplicación aplica sus migraciones.

El script automations/deployment/migrate_domains.py inspecciona el clúster antes de actuar.

~~~powershell
python automations/deployment/migrate_domains.py --container urbanmove-postgres
~~~

Para clonar datos existentes, detener previamente las aplicaciones conectadas a las bases fuente y ejecutar el plan con --apply. El comando necesita privilegios de administración y los scripts montados por Compose.

~~~powershell
python automations/deployment/migrate_domains.py --container urbanmove-postgres --apply
~~~

Clona urbanmove_identity a urbanmove_users y urbanmove_rides o rides a urbanmove_rentals cuando el destino aún no existe. Retiene las bases originales. Requiere fuentes sin sesiones abiertas y rechaza múltiples fuentes para el mismo destino. Los destinos existentes se conservan y no reciben una copia adicional. Verificar el inventario antes de inicializar un destino vacío que pretenda sustituir a una fuente con datos.

El resto de bases antiguas del SQL original eran planificación sin tablas operativas. Si una instalación añadió tablas a esos dominios, se necesita una migración específica de sus datos y reglas antes de consolidarlos. El script cubre los dos servicios previamente funcionales dentro del clúster seleccionado.

### Añadir Historial a un volumen existente

Docker solo ejecuta el bootstrap al crear el volumen, así que en uno anterior no existe urbanmove_history. Definir HISTORY_DB_PASSWORD en .env, recrear el contenedor con la imagen nueva y relanzar el bootstrap. El volumen y sus datos se conservan.

~~~powershell
docker compose up --build -d postgres
docker compose exec postgres sh /docker-entrypoint-initdb.d/10-domains.sh
~~~

El script es idempotente: omite los roles y las bases que ya existen y no cambia sus contraseñas. Si HISTORY_DB_PASSWORD está vacía, avisa y continúa con las demás.

## Demo independiente

compose.rides.yaml conserva la base rides, el volumen y el puerto. Mover la carpeta a rentals conserva también data/ usado por H2. Su integración con las bases canónicas puede hacerse después de verificar copias y resultados.

## Traslado entre entornos

Procedimiento propuesto para un cambio de destino. El script de clonación anterior solo cubre la migración local indicada.

1. Pausar escrituras, drenar las colas y registrar el punto de corte y los eventos pendientes.
2. Exportar PostgreSQL por servicio, MongoDB de Telemetría y los objetos del lago con manifiesto y sumas de comprobación. Conservar el origen recuperable.
3. Restaurar en destino vacío. Reconciliar identidades externas, recuentos, saldos y eventos pendientes. Regenerar cachés y verificar los datos derivados y los permisos.
4. Ejecutar las pruebas antes de habilitar tráfico. Si fallan antes de admitir escrituras, reabrir el origen. Si el destino ya recibió cambios, detener escrituras y reconciliar las modificaciones antes de volver.

## Verificación

Comparar usuarios, sesiones, viajes y outbox antes y después. Ejecutar Flyway, pruebas existentes, login y ciclo de viaje. Verificar que un rol recibe denegación al conectar con otra base. Los marts se reconstruyen desde el lago, conservando objetos y manifest por generación.
