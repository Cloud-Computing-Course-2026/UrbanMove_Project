# F10 · Demand-driven relocation

**US-17 (#41), F10 (#91). Fleet 3.4.0 implements proposals, decisions and order commands.**
[Published operations](../../src/main/resources/static/openapi.yaml) ·
[AsyncAPI](asyncapi.yaml) |
[Event schema](relocation.v1.schema.json) · [Acceptance scenarios](acceptance.md) ·
[Architecture decisions](../../../../../docs/adr/README.md)

## Implemented scope

PUT `/api/v3/fleet/relocation-proposals/{proposalId}` stores an immutable
PENDING v1 receipt with the authenticated service actor and submission time.
Migration [V11](../../src/main/resources/db/migration/V11__relocation_proposals.sql)
enforces both identity and business keys across replicas. An identical
retry returns the original receipt. Changing the ID for the same demand
key or reusing the ID for another request returns 409. GET by ID returns
the proposal and its ETag. GET on the collection lists pending submissions.
PUT `/api/v3/fleet/relocation-proposals/{proposalId}/decision` requires the
pending ETag and an ADMIN operator. A rejection records the reason locally.
Acceptance creates a RESERVED order with the same ID. Query it through
GET `/api/v3/fleet/relocation-orders/{orderId}`. Both decisions remove the
submission from the pending queue. Repeating submission still yields its
original PENDING receipt. Physical dock integration, demand
calculation and automatic submission remain pending.

Use PUT /relocation-orders/{orderId}/commands/{commandId} with the current
If-Match order tag and the responsible operator token. Reuse the same ID,
body and tag on retry. START commits IN_TRANSIT before requesting departure.
A 503 can therefore mean authorization is still pending. Fleet persists the
Stations request ID and retries unfinished work after the worker lease expires.
COMPLETE requires destination evidence. CANCEL requires a reason and either
settles at origin with evidence or stops departure and enters RECONCILING.
RECONCILE requires evidence from Stations confirming origin or destination.
Only terminal transitions release the matching assignment. The order,
vehicle changes, command receipt and outbox entries commit together.

### Decision recovery

[V12](../../src/main/resources/db/migration/V12__relocation_decisions.sql)
persists the intent before PREPARE. The Stations client uses FLEET_IDENTITY_URL,
FLEET_STATIONS_URL and FLEET_RELOCATION_CLIENT_SECRET. It verifies the current
receipt before the second Fleet transaction. Fleet rechecks the asset under
the F04 lock and commits assignment, transfer, history, order, receipt and
two Outbox entries together. History and Analytics need explicit bindings
for the relocation key before broker rollout.

If the asset changed, persist ABORTING and retry ABORT_PREPARATION with the
same compensation ID until confirmed. A definitive refusal or completed
compensation ends that attempt. Use fresh evidence for a new attempt.
An uncertain result keeps the original intent. Retry with identical body
and If-Match. Recovery polls every 30 seconds for up to ten intents older
than a minute. A one-minute worker lease limits concurrent calls. No Fleet
row lock spans an HTTP request.

### Integration check

From `applications` with JDK 21, Python 3.10+ and Docker:

```sh
./mvnw -B -ntp -pl services/users,services/stations,services/fleet -am package -DskipTests
python services/fleet/e2e/relocation_decisions.py
```

This runs packaged services against separate temporary PostgreSQL databases.
The test supplies synthetic docking and demand fixtures, exercises real grants,
replays acceptance and rejects a second proposal after the last slot is held.
After cancellation and reconciliation at origin, a new order reuses that slot.
The test-only Stations launcher DockFixture passes synthetic departure and
arrival observations to Relocations.observe via standard input. No sensor
endpoint is exposed. Before arrival, COMPLETE returns 503 and Fleet retains
the assignment. After arrival, the same request completes the order. The
test verifies replay, vehicle availability and the Stations settlement receipt.

## Ownership and permissions

Fleet owns proposals, decisions, orders and vehicle exclusion (ADR-01, ADR-14,
ADR-17). All integrations use ports and public service contracts (ADR-16).
No component reads another database. Identity 1.3.0 issues the grants below.
Require a valid Fleet audience, issuer, signature, lifetime, subject and scope
on every call, including retries. Reject invalid credentials with 401 and
insufficient grants or an actor mismatch with 403 before exposing resource data.

* The scheduled relocation function (#18, ADR-06) alone submits proposals as
  service subject `relocation_proposal` with `fleet.relocation.propose`.
  It reads a reproducible Analytics demand window and availability observations.
  Persist the source window, rule revision and inputs in Analytics for audit.
  Submit only eligible routes between distinct stations. Replay the same UUID
  per (window, origin, destination, vehicle type), including after restart.
  Fleet enforces uniqueness of both keys (ADR-24 RP-REC-01). A different ID
  for an existing key conflicts. Demand never directly changes availability.
* Human ADMIN users with `fleet.relocate` may list pending proposals, inspect
  proposals and orders, and decide. On acceptance responsibleId must equal
  the authenticated user UUID. Only that operator can command the order.
  Keep actor, decision, reason, evidence references, versions and timestamps
  in Fleet audit history. Do not publish operator details.
* GET the pending queue by exclusive UUID cursor. Return the last ID as
  nextAfter only when another page exists. Restart at the beginning to pick
  up concurrent inserts behind the cursor. GET by ID returns current state.
  An accepted proposal's ID is also its order ID in a separate namespace.

## Transitions and exclusion

Submission creates PENDING v1 without a claim. REJECT with a nonblank reason
sets REJECTED v2 permanently. ACCEPT requires PENDING, a matching vehicle type
and version, AVAILABLE with no assignment, transfer or open intervention,
verified origin and a destination capacity hold. Atomically set ACCEPTED v2
and create exactly one RESERVED order v1. Both decisions are final.

| Current order | Command and proof | Result | Vehicle |
| --- | --- | --- | --- |
| RESERVED | START with valid hold | IN_TRANSIT | keep claim |
| IN_TRANSIT | COMPLETE with confirmed destination | COMPLETED | release |
| RESERVED or IN_TRANSIT | CANCEL with reason and confirmed origin | CANCELLED | release |
| RESERVED or IN_TRANSIT | CANCEL with reason, no proof | RECONCILING | keep claim |
| RECONCILING | RECONCILE with confirmed origin | CANCELLED | release |
| RECONCILING | RECONCILE with confirmed destination | COMPLETED | release |

Every other transition conflicts. Terminal states are immutable. Increment
order version once per change. Lock the same vehicle row as F04 and recheck
all local preconditions in PostgreSQL. Use the existing unique active assignment
with holder `service:fleet`, a fresh internal operation UUID and
`assets.transfer_id` pointing to the order. The vehicle remains ASSIGNED.
F04, F11, other transfers, retirement and F05 withdrawal cannot override the
claim. Fresh F12 reads exclude it. Only the matching live order, operation
and holder can clear both references and restore AVAILABLE. Advance vehicle
version on claim and release, never for a change limited to the order.

## Station evidence and recovery

The operator supplies a fresh evidenceId to name a proof request, never
the proof itself. Bind this ID to the authenticated intent before calling
Stations. Only a matching Stations receipt authorizes the transition.
Persist the PREPARE ID for subsequent actions. START queues departure
authorization with its local commit. Physical departure must wait for
Stations to confirm it. CANCEL without evidence requires STOP_DEPARTURE
before entering RECONCILING. Keep the claim while an outcome is uncertain.
The [action table](../../../stations/docs/f10/README.md#exchange) defines
the exact sequence. Report internal credential errors as 503 to the caller.

Stations owns occupancy. Zone membership from Geolocation cannot prove docking.
The Stations port must return an authenticated, durable receipt by
evidenceId bound to order, vehicle, station, action, station version and time.
Fleet verifies it server to server outside row locks. Acceptance needs an
exclusive, fenced origin confirmation and destination hold valid through
commit. START authorizes departure. Stations records physical departure and
arrival once per order and movement, checking capacity atomically. Terminal
proof must attest final occupancy at the specified endpoint and settle unused
capacity. Reject stale, revoked, mismatched or reused evidence. Never infer
arrival from elapsed time or a caller's coordinates.

Persist a recoverable intent before requesting external effects. Serialize
competing intents for the same order. Retry Stations with the same intent ID
or look up its receipt after lost responses. Recheck the order and assignment
before committing. Compensate unused holds idempotently only after confirmed
local failure. Unknown outcomes require recovery, never blind compensation
or timeout release. With uncertain location use CANCEL without evidence to
request reconciliation. Retain the claim until authoritative proof arrives.

## HTTP and delivery guarantees

PUT identifies a submission, one decision per proposal, or a command UUID
within an order. Persist the authenticated actor, normalized body, target
and original precondition with the immutable result. Return 201 on commit.
After authorization, identical retries return 200 with the original snapshot
before checking current versions or contacting Stations. Changed intent at
the same committed key returns 409. GET supplies the latest strong ETag
(`"proposal-{uuid}-{version}"` or `"order-{uuid}-{version}"`).
Decisions and commands require the corresponding single exact If-Match.
Missing gives 428, malformed gives 400, stale tag or vehicleVersion gives
412. Unknown resources give 404, incompatible state 409, inconsistent routes
or proof 422. For 503 or lost responses retry unchanged. Use Fleet Problem errors.

Commit each effective change, receipt, F06 history and Outbox together.
Keep existing VehicleAssigned and VehicleReleased on effective vehicle changes.
Emit RelocationOrderCreated on acceptance, RelocationOrderCompleted only on
confirmed completion, RelocationOrderChanged for every other order change.
No order event on submission, rejection or replay. Follow AsyncAPI recovery
rules. History and Analytics must explicitly bind the new five-part routing
keys before rollout. The existing `urbanmove.fleet.*.v1` binding misses them.
Map the completed type to `RelocationOrderCompleted` for the data mart and
count each order once. Consumers never release vehicles (ADR-22).

## Adoption and checks

Review the [Stations protocol](../../../stations/docs/f10/README.md),
[Analytics window](../../../analytics/docs/f10/README.md),
[scheduler mapping](../../../../lambdas/relocation_proposal/README.md) and
[Identity grants](../../../users/docs/f10/README.md) together.
Stations implements its HTTP boundary. Physical observations, Analytics,
scheduler integration and Fleet consumer bindings remain pending.
Fleet v3.4.0 preserves vehicle events (ADR-13). Run from the repository root with
the dependencies in `automations/integration/requirements.txt` installed.

```sh
python applications/services/fleet/docs/f10/check.py
```

This checks OpenAPI separately and combined, example payloads, selected
negative cases and the event schema against AsyncAPI examples. It does
not validate the whole AsyncAPI specification or run the acceptance flows.
