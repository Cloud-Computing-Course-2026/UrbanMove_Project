# Dominio geolocation

Módulo Maven Java 17 agregado al reactor de 13 dominios. Tiene aplicación Spring Boot, salud Actuator, conexión privada PostgreSQL y migración Flyway en src/main/resources/db/migration.

Se activa en Compose mediante el perfil domains. La aplicación aplica su esquema al iniciar. Fleet 3.1.0 consumes the membership API for F12.

Consultar [propiedad de datos](../../../docs/propiedad-datos.md), [despliegue](../../../docs/despliegue.md) y el [registro ADR](../../../docs/adr/README.md).

## Catálogo de zonas (US-03)

Una zona tiene nombre, geocerca, estado y si permite aparcar. [Contrato OpenAPI](src/main/resources/static/openapi.yaml), publicado en `/openapi.yaml`.

| Operación en `/api/v1/geolocation` | Permiso del token | Quién |
| --- | --- | --- |
| `GET /zones`, `GET /zones/{zoneId}` | `geolocation.zones.read` | Cualquier persona; solo ve las activas |
| `GET /zones?includeInactive=true` | `geolocation.zones.manage` | ADMIN |
| `POST /zones`, `PUT /zones/{zoneId}`, `PUT /zones/{zoneId}/status` | `geolocation.zones.manage` | ADMIN |

- Una zona nace inactiva y no se borra, se desactiva. Editarla no cambia su estado.
- La geocerca se valida al guardarla con la misma lectura que usa la búsqueda de Flota (`GeoFence`).
- El nombre es único sin distinguir mayúsculas. Repetir un alta devuelve 409 y no crea otra zona.
- Dos ediciones a la vez: queda la última. No hay control de versión porque las zonas cambian poco y solo las toca ADMIN.
- La capacidad de los aparcamientos es de Estaciones (ADR-01).
- Un token sin el permiso recibe 403 antes de leer el cuerpo. Los permisos los define el [contrato del token](../users/docs/contrato-token.md).

La migración V3 añade `parking_allowed`, a `false` en las zonas que ya existan, y el nombre único. Si encuentra nombres repetidos se para, indica cuáles son y no modifica nada: hay que corregirlos a mano y volver a arrancar.

El código sigue el ADR-16: `domain` y `application` no conocen Spring ni JDBC, y `GeolocationArchitectureTest` lo comprueba.

Pendiente: [recibir posiciones](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/113).

## Comprobar el aparcamiento

`POST /api/v1/geolocation/parking-checks` responde a Viajes si se puede aparcar en un punto **o** en una zona. Solo lee, así que se puede repetir. Está en el mismo [contrato OpenAPI](src/main/resources/static/openapi.yaml).

```json
{"latitude": 28.14, "longitude": -15.43}
{"zoneId": "00000000-0000-0000-0000-000000000002"}
```

| Respuesta | Qué significa | Qué hace Viajes |
| --- | --- | --- |
| 200 con `allowed: true` | Sí | Puede cerrar el viaje |
| 200 con `allowed: false` | No. `reason`: `ZONE_NOT_FOUND`, `ZONE_INACTIVE`, `PARKING_NOT_ALLOWED` u `OUTSIDE_ZONES` | No cierra y se lo explica al usuario |
| 503, 500, o sin respuesta a tiempo | **Ni sí ni no:** no se ha podido comprobar | Mantiene el viaje abierto y repite la misma petición |
| 400, 401 o 403 | Tampoco es una respuesta | Mantiene el viaje abierto y corrige la petición o renueva el token |

- **Zonas solapadas:** si alguna zona activa que contiene el punto prohíbe aparcar, gana la que prohíbe. Así se puede vetar una plaza dentro de un barrio. El borde cuenta como dentro y las inactivas no cuentan.
- **Con `zoneId`** solo se mira esa zona: no se sabe si el vehículo está en una parte vetada por otra. Si se conoce el punto, es mejor enviarlo.
- **Geocerca ilegible:** si una zona activa no se puede leer, cualquier punto recibe 503. Ignorarla podría permitir aparcar donde está prohibido. El identificador de la zona queda en los registros para que un ADMIN la corrija o la desactive.
- **Permiso:** solo el servicio `rentals` con `geolocation.parking.check`. Una persona o Flota reciben 403, y Viajes recibe 403 en el catálogo y en la consulta de vehículos.
- **Base de datos caída:** el 503 llega en unos 3 segundos.

### Zonas de la demo

[demo/zones.sql](demo/zones.sql) añade Triana, Las Canteras y Zona restringida, con los mismos UUID y nombres que la [demo de Viajes](../rentals/README.md). No es una migración: el servicio nunca lo ejecuta. Se puede repetir y no toca las zonas que ya existan. Con Geolocalización ya arrancada, desde la raíz:

```sh
docker compose cp applications/services/geolocation/demo/zones.sql postgres:/tmp/zones.sql
docker compose exec postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d urbanmove_geolocation -f /tmp/zones.sql'
```

## F12 vehicle membership

The [OpenAPI document](docs/zone-membership.yaml) is served at
`/zone-membership.yaml`. Send a JSON object with a `vehicleIds` array of
0–100 unique UUIDs to `POST /api/v1/geolocation/zones/{zoneId}/vehicle-membership`.
The result contains only matching IDs in request order. This read-only
operation neither claims vehicles nor determines availability.

Configure `JWT_ISSUER` and `JWT_SECRET` as in Identity (HS256, at least
32 bytes). Fleet authenticates with the [F12 service token](../users/docs/contrato-token.md#f12-service-grant).
Geolocation never needs Fleet's client secret. Invalid tokens return 401,
insufficient permissions 403 and invalid batches 400.

Migration V2 leaves existing and new zones inactive by default. Review
each geofence before explicitly activating it. Store GeoJSON Polygon or
MultiPolygon geometries in `zones.geofence` using closed rings of 2D
longitude/latitude pairs. Local planar containment includes boundaries and
excludes hole interiors. Split geometries at the antimeridian before storage.
Unknown or inactive zones return 404 even with zero candidates.

The latest `resource_positions.observed_at` must be within the inclusive
window ending at the evaluation instant. `GEOLOCATION_POSITION_MAX_AGE_SECONDS`
defaults to 120. Missing, old or future positions are omitted. An invalid
positive-integer setting, unusable active geometry or database failure returns
503. Position ingestion is pending.

## Verification

Run `./mvnw -B -ntp -pl services/geolocation -am verify` from `applications/`
with JDK 21. For integration tests set `GEOLOCATION_TEST_DB_URL` to a disposable
PostgreSQL JDBC URL and set `DB_USER` and `DB_PASSWORD`. Flyway applies migrations
and test fixtures roll back. Without the URL the database tests are skipped.

Recorrido con los tokens reales de Identidad, en un entorno aparte con sus propios volúmenes. Usa los mismos puertos que el entorno habitual, que debe estar parado. Desde la raíz:

```sh
docker compose -f docker-compose.yml -f applications/services/geolocation/e2e/compose.temporal.yaml --profile domains up -d --build identity-service geolocation-service fleet-service
python applications/services/geolocation/e2e/zonas.py
python applications/services/geolocation/e2e/aparcamiento.py
```

`aparcamiento.py` añade las zonas de la demo, comprueba los permisos de Viajes con Flota real y para PostgreSQL un momento para ver el 503. Solo actúa sobre ese entorno aparte. Necesita `FLEET_CLIENT_SECRET` en `.env`, que viene vacío en `.env.example`.

Geolocation CI los ejecuta con las imágenes Docker y repite además el [recorrido F12 de Flota](../fleet/e2e/zone_search.py).
