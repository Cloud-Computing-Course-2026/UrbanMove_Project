# Migración de dominios y datos

## Código

Identidad se ubica en services/users y Viajes en services/rentals. Sus paquetes, contratos, nombres de eventos y migraciones existentes se conservan. Perfiles e historial personal tienen migración V4 en Usuarios. Las guías previas se conservan bajo docs/ del dominio receptor. La planificación compartida se ubica en libs/shared.

Flota incorpora inventario, disponibilidad, adquisiciones y recolocación. Mantenimiento incorpora incidencias. Estaciones y Geolocalización tienen esquemas propios. Monedero, Tarifas y Administración tienen migraciones iniciales. Sus operaciones de negocio requieren implementación adicional.

## Bases existentes

infra/init.sql crea 12 bases PostgreSQL canónicas con un rol por dominio. Telemetría usa urbanmove_telemetry en MongoDB. En volúmenes nuevos el bootstrap provisiona permisos. Cada aplicación aplica sus migraciones.

El script infra/migrate_domains.py inspecciona el clúster antes de actuar.

~~~powershell
python infra/migrate_domains.py --container urbanmove-postgres
~~~

Para clonar datos existentes, detener previamente las aplicaciones conectadas a las bases fuente y ejecutar el plan con --apply. El comando necesita privilegios de administración y los scripts montados por Compose.

~~~powershell
python infra/migrate_domains.py --container urbanmove-postgres --apply
~~~

Clona urbanmove_identity a urbanmove_users y urbanmove_rides o rides a urbanmove_rentals cuando el destino aún no existe. Retiene las bases originales. Requiere fuentes sin sesiones abiertas y rechaza múltiples fuentes para el mismo destino. Los destinos existentes se conservan y no reciben una copia adicional. Verificar el inventario antes de inicializar un destino vacío que pretenda sustituir a una fuente con datos.

El resto de bases antiguas del SQL original eran planificación sin tablas operativas. Si una instalación añadió tablas a esos dominios, se necesita una migración específica de sus datos y reglas antes de consolidarlos. El script cubre los dos servicios previamente funcionales dentro del clúster seleccionado.

## Demo independiente

compose.rides.yaml conserva la base rides, el volumen y el puerto. Mover la carpeta a rentals conserva también data/ usado por H2. Su integración con las bases canónicas puede hacerse después de verificar copias y resultados.

## Verificación

Comparar usuarios, sesiones, viajes y outbox antes y después. Ejecutar Flyway, pruebas existentes, login y ciclo de viaje. Verificar que un rol recibe denegación al conectar con otra base. Los marts se reconstruyen desde el lago, conservando objetos y manifest por generación.
