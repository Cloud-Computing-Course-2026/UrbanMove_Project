# F12 - Available vehicle search by zone

**Proposed for US-05 (#7) and US-03 (#8). No endpoints deployed.**
The [Fleet addition](openapi.yaml) targets 3.1.0 on the existing v3 API.
The [Geolocation operation](../../../geolocation/docs/zone-membership.yaml)
is a proposed first internal interface. Draft 2 records the F12 decisions for
review under #88. Implementation and cross-service verification are pending.

## Ownership and compatibility

Under [ADR-01, ADR-13, ADR-14 and ADR-17](../../../../../docs/adr/README.md),
Fleet owns availability and exclusive assignment. Geolocation owns positions,
zone lifecycle and point-in-geofence evaluation. Stations owns parking capacity.
Use authenticated HTTP across these boundaries, with no shared tables.
Search changes no state, emits no events and grants no right to open a vehicle.
Only the existing Reservations claim can secure it. Handle a competing claim
with the existing 409 flow. Rentals still validates start and end restrictions.

Keep all 17 [published operations](../../src/main/resources/static/openapi.yaml)
unchanged. A distinct path leaves the catalog's strict unknown-parameter
behavior intact. Do not send zoneId to listVehicles. At implementation merge
the new path into the single Fleet document, converting external component
references to local references. No parallel runtime or client migration.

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
   invalid freshness policy yields 503. The initial zone schema still lacks
   the flag. Fleet cannot override either decision.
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
Fleet consumption and Geolocation validation are pending. Use client credentials and a service token exclusively for Geolocation.
Never forward the user's token. Deploy Identity support and Geolocation first,
then Fleet and finally opt-in search clients. Roll back by disabling the new
client flow first. Never substitute unfiltered results for a zone search.

Before release, run provider and consumer tests covering both OpenAPI examples,
401/403, malformed filters, empty and inactive zones, missing and stale positions,
boundary timestamps, overlaps, failure after a successful batch and a concurrent
claim after search. With stable data, test 101 candidates with matches only at
positions 100 and 101 and limit 1. The second page must return item 101 once.
Test changed zone and changed limit separately. Verify a sparse zone cannot
produce a false empty page on timeout. These are pending runtime checks.

For draft validation from the repository root, run
`uv run --no-project --with openapi-spec-validator==0.7.2 python applications/services/fleet/docs/zone-search/check.py`.
