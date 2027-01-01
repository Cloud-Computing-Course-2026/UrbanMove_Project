# Dominio geolocation

Módulo Maven Java 17 agregado al reactor de 13 dominios. Tiene aplicación Spring Boot, salud Actuator, conexión privada PostgreSQL y migración Flyway en src/main/resources/db/migration.

Se activa en Compose mediante el perfil domains. La aplicación aplica su esquema al iniciar. Fleet 3.1.0 consumes the membership API for F12.

Consultar [propiedad de datos](../../../docs/propiedad-datos.md), [despliegue](../../../docs/despliegue.md) y el [registro ADR](../../../docs/adr/README.md).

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
503. Position ingestion and zone administration are outside this endpoint.

## Verification

Run `./mvnw -B -ntp -pl services/geolocation -am verify` from `applications/`
with JDK 21. For integration tests set `GEOLOCATION_TEST_DB_URL` to a disposable
PostgreSQL JDBC URL and set `DB_USER` and `DB_PASSWORD`. Flyway applies migrations
and test fixtures roll back. Without the URL the database tests are skipped.
