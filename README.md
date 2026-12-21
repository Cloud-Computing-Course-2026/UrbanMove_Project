# UrbanMove

Monorepo de 14 dominios conforme al [registro ADR](docs/adr/README.md), con Java/Maven, procesamiento Python, PostgreSQL, MongoDB y lago S3.

El [ADR-06](docs/adr/ADR-06-infraestructura-como-codigo-modular.md), aceptado el 15 de diciembre de 2026, define la infraestructura Terraform para Docker local y AWS. El diseño combina ECS Fargate para cargas permanentes y AWS Lambda para tres funciones puntuales. Su implementación y verificación siguen pendientes; los comandos de este README utilizan Compose. El [plan de implementación](docs/plan-implementacion.md) organiza las entregas y sus dependencias.

El diseño adoptado incluye [ADR-13](docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) sobre contratos, [ADR-14](docs/adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) sobre movilidad y [ADR-16](docs/adr/ADR-16-arquitectura-hexagonal.md) sobre arquitectura hexagonal. [Flota](applications/services/fleet/docs/especificacion.md) es el primer piloto previsto para verificar estas decisiones.

## Dominios

~~~text
applications/services/
  users/             Identidad y perfiles
  fleet/             Inventario, asignaciones y operaciones de flota
  stations/          Estaciones y capacidad
  reservations/      Reservas
  rentals/           Viajes y tarifa aplicada
  wallet/            Monedero
  pricing/           Tarifas
  maintenance/       Incidencias e intervenciones
  telemetry/         Mediciones MongoDB
  geolocation/       Zonas, geocercas y posiciones
  notifications/     Entregas
  analytics/         Consulta de los tres marts
  administration/    Auditoría y administración
  history/           Historial de usuario y de vehículo
~~~

El código está en `applications/`, los scripts de automatización en `automations/` y las fuentes de la memoria en `documents/`, según el [ADR-23](docs/adr/ADR-23-estructura-del-repositorio.md). Compose se ejecuta desde la raíz del repositorio y Maven desde `applications/`.

El POM padre (`applications/pom.xml`) agrega los 14 módulos. Compilar desde `applications/` con JDK 21, manteniendo Java 17 como nivel de los módulos compatibles.

~~~powershell
cd applications
./mvnw.cmd -B -ntp clean verify
~~~

En Linux y macOS se usa `./mvnw -B -ntp clean verify`. La CI utiliza el wrapper de `applications/` con Maven 3.9.16. Los wrappers de cada servicio se mantienen para los flujos locales existentes.

[Domains](.github/workflows/domains.yml) comprueba en paralelo el reactor Java, los marts de Python 3.12 y la configuración de Compose. El control `verify` exige que pasen los tres. Si falla la descarga de Maven, revisar el paso «Preparar Maven Wrapper». Solo se reintenta el arranque de Maven. Para reproducir las otras dos comprobaciones desde la raíz del repositorio, ejecutar

~~~sh
python -m unittest discover -s applications/lambdas/data_marts -v
docker compose --profile domains --profile rentals-demo config --quiet
~~~

Usuarios conserva /auth, /admin, los paquetes y contratos de Identidad. Alquileres conserva /rides, outbox, migraciones y tarifa de Viajes. Los artefactos identity y rides mantienen sus identificadores para compatibilidad.

## Arranque

Preparar .env desde .env.example y definir JWT_SECRET.

~~~powershell
docker compose up --build -d
~~~

Arranca Usuarios mediante la clave compatible identity-service, Reservas, Telemetría, Analítica, el consumidor de eventos y PostgreSQL/RabbitMQ/MongoDB/LocalStack. El perfil domains activa los demás módulos relacionales: Flota tiene [API de asignación y liberación](applications/services/fleet/README.md) e Historial la [consulta del historial propio](applications/services/history/README.md); los restantes conservan migraciones y arranque, con operaciones de negocio pendientes.

~~~powershell
docker compose --profile domains --profile rentals-demo up --build -d
~~~

rentals-demo incorpora Viajes al entorno común en 8107 usando su adaptador demo. La [demo independiente](compose.rides.yaml) conserva su volumen, puerto 8082 y comando original.

~~~powershell
docker compose -f compose.rides.yaml up --build -d
~~~

Los puertos de infraestructura pueden colisionar si se ejecutan juntos en el mismo host. La integración remota de movilidad sigue pendiente.

## Almacenamiento y marts

Cada dominio relacional tiene base y rol propios. Telemetría usa MongoDB. El lago conserva raw/trusted/curated. analytics-worker tiene cola y DLQ propias y reconstruye mobility, economy y maintenance desde eventos existentes.

Los tres snapshots se activan en una única transacción de Analítica. Consultar GET /api/v1/analytics/marts y GET /api/v1/analytics/marts/{mart} en 8114. Un mart sin snapshot devuelve 503.

Telemetría permite POST /api/v1/telemetry/measurements y GET /api/v1/telemetry/measurements/{id} en 8105. El identificador arbitra reintentos y conflictos.

## Volúmenes existentes

Los scripts de inicialización se ejecutan al crear un volumen. Para actualizar PostgreSQL anterior, consultar [migración](docs/migracion-dominios.md) antes de arrancar las aplicaciones con bases nuevas. La demo conserva su configuración independiente.

## Pruebas y documentación

~~~powershell
python -m unittest discover -s applications/lambdas/data_marts -v
~~~

Consultar [arquitectura](docs/arquitectura.md), [despliegue](docs/despliegue.md), [propiedad de datos](docs/propiedad-datos.md), [analítica](docs/analitica.md) y [pruebas](docs/pruebas-y-demostracion.md).

Perfiles se integra en Usuarios y sirve /profiles en 8100. Su consumidor UserRegistered conserva deduplicaci?n y DLQ.
