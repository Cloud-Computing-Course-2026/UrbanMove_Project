# F12 - Available vehicle search by zone

**F12 (#88) for US-05 (#7) and US-03 (#8).**
The [original proposal](openapi.yaml) is the compatibility baseline for Fleet 3.1.0.
The [Geolocation operation](../../../geolocation/docs/zone-membership.yaml)
is implemented in Geolocation 1.0.0. The three-service check below runs against packaged applications.

## Ownership and compatibility

Under [ADR-01, ADR-13, ADR-14 and ADR-17](../../../../../docs/adr/README.md),
Fleet owns availability and exclusive assignment. Geolocation owns positions,
zone lifecycle and point-in-geofence evaluation. Stations owns parking capacity.
Use authenticated HTTP across these boundaries, with no shared tables.
Search changes no state, emits no events and grants no right to open a vehicle.
Only the existing Reservations claim can secure it. Handle a competing claim
with the existing 409 flow. Rentals still validates start and end restrictions.

The [published API](../../src/main/resources/static/openapi.yaml) adds one
operation and retains the 17 existing operations. Do not send zoneId to
listVehicles. The catalog and zone search use separate cursor formats.

## Configuration

Set the same dedicated random `FLEET_CLIENT_SECRET` (at least 32 bytes) on
Fleet and Identity. Blank credentials disable zone search (503). Rotation
invalidates outstanding zone cursors. All replicas must share the same secret.
Fleet reuses its service token until 60 seconds before expiry. It never caches
pages. Compose sets `FLEET_IDENTITY_URL` and `FLEET_GEOLOCATION_URL` to internal
service addresses. Local defaults are http://localhost:8100 and http://localhost:8102.
Use trusted service endpoints and protected transport outside local development.

`FLEET_ZONE_TIMEOUT_MS` defaults to 5000 for the complete search. Fleet checks
the remaining time around catalog reads and limits each HTTP attempt to the
smaller of two seconds and the remaining budget. A single retry is allowed
for transient I/O errors, timeouts and HTTP 502/503/504. An in-flight database
read can finish after the deadline, in which case its result is discarded.

## Client example

With a Fleet bearer token granting fleet.read, request
`GET /api/v3/fleet/zones/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa/available-vehicles?vehicleType=BICYCLE&limit=1`.
For the two candidate IDs in the Geolocation example, only the second matches.
If there are no other matches, return 200 with this VehiclePage.

```json
{
  "items": [{
    "id": "22222222-2222-4222-8222-222222222222",
    "vehicleType": "BICYCLE",
    "status": "AVAILABLE",
    "version": 4
  }],
  "nextCursor": null
}
```

Authenticate before validating input. Reject status (even AVAILABLE),
unknown or repeated fields, malformed UUIDs, invalid limits and invalid
cursors with 400. Missing or invalid credentials yield 401 and insufficient
scope yields 403. All errors use application/problem+json.

## Page construction

1. Combine id, vehicleType and AVAILABLE with AND. Read candidates in ascending
   PostgreSQL UUID order, strictly after the cursor. Use batches of at most 100.
   Release database resources before calling Geolocation.
2. Submit each batch once per attempt. If the first batch is empty, send an
   empty list to distinguish an unknown or inactive zone (404) from a valid
   zone with no matches (200, empty items and null nextCursor).
3. Geolocation checks the latest observation per vehicle against the requested
   active geofence, including its boundary. Overlapping zones can both match.
   At evaluation time T in UTC accept observations in [T − maxAge, T].
   Geolocation owns `GEOLOCATION_POSITION_MAX_AGE_SECONDS` (positive integer,
   default 120). Use observation time, even for delayed deliveries. Missing,
   stale or future positions exclude only that vehicle from this search.
   Fleet never changes availability because of position age. The default is
   an initial policy to verify against telemetry cadence before rollout.
   Geolocation owns the administrative boolean `active`. Unknown zones and
   `active=false` yield 404. An active zone with an unusable geofence or an
   invalid freshness policy yields 503. Migration V2 adds the flag, initially false. Fleet cannot override either decision.
4. Continue after the last scanned candidate even when a batch has no matches.
   Stop at limit + 1 matches or exhaustion. Return at most limit items.
   Only if another match exists, issue an opaque cursor bound to this operation,
   zone, id, vehicleType and the **last returned** UUID. Allow limit changes.
   Reject tampering, foreign catalog cursors and changed filters. Never skip
   the lookahead item. Re-evaluate each page against live data.
5. Apply an overall request deadline and bounded per-call timeouts. Retry only
   transient failures within that budget. If the budget expires, a batch fails,
   or a response contains duplicates, foreign IDs or invalid order, discard the
   page and return 503. Only a confirmed zone absence/inactivity maps to 404.
   Internal authentication failures also map to 503. Avoid caching results or
   logging tokens, positions or candidate lists. Measure latency and batches
   for sparse zones before rollout.

## Dependencies and acceptance

Identity supports Fleet via `FLEET_CLIENT_SECRET` for audience geolocation,
subject fleet and scope geolocation.membership.read under the
[F12 token extension](../../../users/docs/contrato-token.md#f12-service-grant).
Use client credentials and a service token exclusively for Geolocation.
Never forward the user's token. Deploy Identity support and Geolocation first,
then Fleet and finally opt-in search clients. Roll back by disabling the new
client flow first. Never substitute unfiltered results for a zone search.

Provider and consumer checks cover the OpenAPI examples,
401/403, malformed filters, empty and inactive zones, missing and stale positions,
boundary timestamps, overlaps, failure after a successful batch and a concurrent
claim after search. With stable data, test 101 candidates with matches only at
positions 100 and 101 and limit 1. The second page must return item 101 once.
Test changed zone and changed limit separately. Verify a sparse zone cannot
produce a false empty page on timeout. The [smoke test](../../e2e/zone_search.py)
creates synthetic zones and positions in disposable PostgreSQL databases.
It starts Identity, Geolocation and Fleet on loopback, uses real tokens,
races a claim against the second page and stops Geolocation to verify 503.
It does not exercise telemetry ingestion or the Reservations application.

With JDK 21, Docker and Python 3.10+ run from `applications/`:

```sh
./mvnw -B -pl services/users,services/geolocation,services/fleet -am package -DskipTests
python services/fleet/e2e/zone_search.py
```

For contract validation from the repository root, run
`uv run --no-project --with openapi-spec-validator==0.7.2 python applications/services/fleet/docs/zone-search/check.py`.
