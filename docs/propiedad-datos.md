# Propiedad y persistencia de los 14 dominios

ADR-01, ADR-02, ADR-17 y ADR-22 fijan catálogo y aislamiento. Cada servicio es propietario de migraciones, datos y credenciales.

| Dominio / carpeta | Almacén canónico | Alcance del esquema |
| --- | --- | --- |
| Usuarios / users | PostgreSQL urbanmove_users | Identidad, sesiones, outbox, API de perfiles y consumidor idempotente |
| Flota / fleet | PostgreSQL urbanmove_fleet | Activos, [recibos de compra y líneas](../applications/services/fleet/docs/acquisitions.md), asignación exclusiva, operaciones, auditoría por versión y Outbox |
| Estaciones / stations | PostgreSQL urbanmove_stations | Capacidad y ocupación |
| Reservas / reservations | PostgreSQL urbanmove_reservations | Reservas, asignaciones pedidas a Flota y outbox. La V4 borra la antigua tabla `vehicles`: los vehículos son de Flota |
| Alquileres / rentals | PostgreSQL urbanmove_rentals | Migraciones y outbox existentes de Viajes |
| Historial / history | PostgreSQL urbanmove_history | Historial de usuario y de vehículo construido con eventos y registro de eventos procesados. El de usuario recoge altas, reservas y viajes, con el coste preliminar que calcula Viajes. Historial de vehículo pendiente |
| Monedero / wallet | PostgreSQL urbanmove_wallet | Ledger y retenciones |
| Tarifas / pricing | PostgreSQL urbanmove_pricing | Versiones de tarifas |
| Mantenimiento / maintenance | PostgreSQL urbanmove_maintenance | Incidencias y órdenes |
| Telemetría / telemetry | MongoDB urbanmove_telemetry | Mediciones por identificador |
| Geolocalización / geolocation | PostgreSQL urbanmove_geolocation | Zonas, con su geocerca, estado y si se puede aparcar, y última posición de cada vehículo, que recibe por eventos. Hoy los publica un simulador, hasta que lo haga Telemetría |
| Notificaciones / notifications | PostgreSQL urbanmove_notifications | Entregas y deduplicación |
| Analítica / analytics | S3 y PostgreSQL urbanmove_analytics | Lago y snapshots de tres marts |
| Administración / administration | PostgreSQL urbanmove_administration | Auditoría |

Cada base relacional tiene un rol propio y acceso público revocado. La cuenta PostgreSQL de administración se reserva para bootstrap y migración. Telemetría usa un usuario MongoDB limitado a su base.

Los dominios previamente planificados tienen esquema y aplicación de arranque. Flota ya implementa [alta, catálogo, edición, baja lógica, retirada técnica, reincorporación, asignación exclusiva y liberación idempotente](../applications/services/fleet/README.md) sobre sus propias tablas. Las operaciones de los restantes dominios planificados requieren implementación. La integración con Reservas y Viajes y las compensaciones distribuidas siguen pendientes, manteniendo los límites actuales de la demo de Viajes.

Historial es un servicio propio según el [ADR-22](adr/ADR-22-historial-como-microservicio-independiente.md). La auditoría de cambios de cada vehículo se queda en Flota. Estaciones separa aparcamientos y capacidad de las zonas y geocercas de Geolocalización. Las guías de transición se conservan dentro del dominio receptor.

Consultar la [migración](migracion-dominios.md) para conservar las bases existentes. La demo mantiene su configuración independiente. Los nombres fuente identity y rides en eventos y artefactos se conservan para sus consumidores.
