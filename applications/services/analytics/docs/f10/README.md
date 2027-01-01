# F10 · Mobility demand windows

**Proposed only.** [OpenAPI](openapi.yaml) · [Fleet](../../../fleet/docs/f10/README.md) ·
[Scheduled function](../../../../lambdas/relocation_proposal/README.md) ·
[Analytics](../../../../../docs/analitica.md) · [ADRs](../../../../../docs/adr/README.md)

Analytics owns this read-only projection of the Mobility mart (ADR-02, ADR-17).
The current active-generation mart endpoints stay unchanged. Today's aggregate
counts cannot identify a station route. Activation requires validated source
facts for reservation demand by zone and type, vehicle availability and docking,
station capacity and holds, and an unambiguous station-to-zone mapping. No
cross-service storage reads. The thresholds from the function draft, signal
definition, timing and ranking below are proposed policy for review.

## Scheduling and provenance

Every quarter hour, the local scheduler or EventBridge invokes the same
`relocation_proposal` use case (ADR-06). For scheduled UTC boundary T, request
`GET /api/v1/analytics/relocation-demand/windows/{windowStart}` with T minus
15 minutes, even on delayed deliveries. Each window is [start, T), in event
time. Authenticate with the function's dedicated `relocation_demand` client.

Finalize once, only when source watermarks cover T and all required versions
through the cutoff are present. Persist the immutable window, source offsets,
curated generation and manifest, rule revision, observations and outcome in
Analytics. Rebuilds must reuse this record. Retain the record and provenance
for replay without automatic expiry. Record late corrections separately for
audit without changing the route, including after rule upgrades. GET reads
only finalized records. Missing, ambiguous or incomplete inputs yield 503,
never a fabricated empty result. A complete window with no route returns
200 with a null candidate.

## Proposed rule `zone-balance-v1`

Deduplicate trusted facts by source and event ID, then count each distinct
reservation created (VehicleReserved) once by its pickup zone and vehicle
type in the interval. The current [reservation event](../../../reservations/src/main/resources/static/asyncapi.yaml)
provides reservationId and vehicleId, not zone or type. Join by vehicleId at
reservation event time to Fleet type, Stations docking and the effective
Geolocation zone mapping through versioned service exports or events.
These historical inputs are prerequisites. Do not substitute current values,
count an unknown as zero or project userId. Use station and Fleet state immediately before T.
For each active station and supported type record docked AVAILABLE vehicles
without an active claim, transfer or intervention. Count each vehicle once.
Free slots exclude occupied and held spaces. Repeat zone totals consistently
on each station row. Sort rows by zone UUID, type and station UUID. No personal
identifiers. The response is one atomic snapshot, without pagination.

* Destination zone has fewer than 3 available vehicles and more than 10
  demand signals. Its receiving station has at least one free slot.
* A different origin zone has more than 5 available vehicles of the same
  type and a station with at least one such vehicle.
* Pick one pair across all types by descending destination signals, ascending
  destination zone availability, descending origin zone availability, then
  ascending type, origin and destination station IDs (canonical ASCII order).
  Return null if no pair qualifies. Exactly 10 signals, 3 at destination or
  5 at origin fail their respective tests.

## Replay and handoff

Use UUIDv5 with the standard URL namespace, UTF-8, lowercase canonical UUIDs,
uppercase type and the exact UTC spelling in OpenAPI. Substitute fields in:

1. `urn:urbanmove:analytics:relocation:{windowStart}` → demandWindowId
2. `urn:urbanmove:fleet:proposal:{demandWindowId}:{originStationId}:{destinationStationId}:{vehicleType}` → proposalId

The function verifies the rule and IDs, skipping null candidates. With a
separate `relocation_proposal` token for Fleet, PUT the candidate's `request`
unchanged to `/api/v3/fleet/relocation-proposals/{proposalId}`. The example
returns 201 initially and 200 on identical replay (ADR-24 RP-REC-01). No
vehicle or slot is claimed here. Fleet independently verifies current state
at acceptance. Rejection never triggers another proposal for this window.

Retry timeouts and 503 with bounded backoff using the same scheduled time,
honoring Retry-After. Renew expired credentials once. Preserve unresolved
triggers for redelivery after investigation. Stop on invalid input, missing
grant, unknown rule, inconsistent projection or Fleet conflict. Never replace
the UUID to bypass a conflict. For a negative HTTP case, a start ending in
`12:01:00Z` is misaligned and must return 400.
