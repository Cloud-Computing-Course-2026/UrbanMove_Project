# F11: reservation-to-ride assignment handoff

**Status: contract merged; implementation started, not deployed.** The
[implementation progress](implementation.md) records domain and persistence work
and the remaining API and integration work. This package prepares
US-05 (#7), with US-07 (#1) and US-08 (#2). It does not close any of those stories.
The current Fleet API remains v2.1.0; Reservations still returns 501 and Rentals
still uses its demo gateway. New routes below are not advertised by FleetSpec.

Sources: [ADR-13](../../../../../docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md),
[ADR-14](../../../../../docs/adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md),
[ADR-16](../../../../../docs/adr/ADR-16-arquitectura-hexagonal.md),
[ADR-17](../../../../../docs/adr/ADR-17-propiedad-y-aislamiento-de-datos.md),
the [current Fleet contract](../../README.md),
[Reservations](../../../reservations/README.md) and
[Rentals](../../../rentals/README.md).

## Contract artifacts and version choice

- [OpenAPI](openapi.yaml): proposed **3.0.0-draft.2**, covering the entire Fleet API, including existing
  inventory, catalog, maintenance actions, history, purchases and assignment operations.
- [AsyncAPI](asyncapi.yaml) and [JSON Schema](handoff.v1.schema.json): proposed new
  `urbanmove.fleet.AssignmentHandoffChanged.v1` fact, separate from vehicle v1 events.
- [Examples](examples.json): successful exchanges, a replay and invalid bodies.
- [Acceptance scenarios](acceptance.md): implementation and integration obligations.

A simple holder update after opening is unsafe: a delayed release can win between
the opening authorization and the transfer. F11 therefore persists a preparation
that prevents release before authorizing physical opening. The existing assignment
remains `ACTIVE`, and its vehicle remains `ASSIGNED` throughout.

Preparation changes release semantics and requires concurrency preconditions.
Under ADR-13 this proposal uses a new major **Fleet API v3** instead of silently
changing v2. The user-selected scope is the entire API with one active version. The contract
is pending implementation and team review; it does not introduce a new ADR. They apply existing ADR-14 invariants without
choosing a saga framework, cloud provider or wallet policy. Direct starts and F10
relocations are outside this increment.

## Authorities and identifiers

| Owner | Exclusive responsibility |
| --- | --- |
| Reservations | User ownership, public reservation UUID, expiry and conditional `CONFIRMED -> STARTING`; durable start intent and reconciliation |
| Rentals (`service:rentals`) | Ride UUID, one physical opening intent, authoritative opening/closing outcome and ride state |
| Fleet | Assignment holder, exclusion, start eligibility, control version and durable handoff receipts |

`operationId` is the existing Fleet assignment UUID. It never changes during the
handoff. `handoffId` is a distinct UUID, generated and persisted by Reservations
before its first Fleet call. `reservationId` is the public reservation UUID, not
its database integer. `rideId` and `openingOperationId` are generated and persisted
by Rentals before opening. All services retain the same tuple across retries.
No service reads another service's tables. `handoffId` is globally unique in Fleet
and permanently bound to its first successful `operationId`; reuse on another
assignment is 409 even though the URI differs.

Fleet binds a handoff to `(operationId, handoffId, reservationId, rideId,
openingOperationId)`, the authenticated source, and the fixed target
`service:rentals`. Callers cannot supply a holder. A reservation, ride or opening
intent cannot be bound to another assignment or handoff. This increment permits
only one handoff per assignment, including an aborted one. A new attempt after
abort requires reconciled cancellation/release and a new reservation/assignment;
it must never reuse the old physical opening intent.

`controlVersion` is a new assignment concurrency counter, initially 0, distinct
from the vehicle's existing `version`. Preparation, transfer, abort and first
release each increment it once. Assignment GET returns a strong opaque ETag,
for example `"assignment-<operationId>-1"`; clients copy it without parsing it.
The ETag in handoff responses describes that assignment's control version at the
recorded transition. Vehicle mutations retain their existing version/history rules.

## Protocol and preconditions

1. Rentals persists ride/start identifiers. Reservations validates the requesting
   user and atomically claims `CONFIRMED -> STARTING` strictly before `expiresAt`,
   persisting the tuple and next action in that local transaction. At equality,
   expiry wins. Cancellation/expiry cannot create release work after `STARTING`.
   An existing release intent excludes this transition.
2. Reservations reads assignment control, then prepares the handoff using its
   ETag. Fleet serializes with release and withdrawal under the vehicle/assignment
   lock. It requires `ACTIVE`, holder `service:reservations`, the expected control
   version, and vehicle `ASSIGNED` with no pending withdrawal, retirement or relocation.
   Fleet stores `PREPARED`, increments controlVersion, and commits its audit/outbox
   atomically. This is the persisted authorization to open for exactly that tuple.
3. Rentals obtains the matching `PREPARED` receipt directly from Fleet and persists
   it before opening. A boolean from a client or a cached vehicle GET is insufficient.
   Rentals serializes workers for the same opening intent. It must not issue an
   opening command without this receipt, or after an abort decision. There is no
   automatic expiry of the receipt.
4. Once opening is conclusively confirmed and persisted, Rentals completes the
   handoff with the preparation ETag and its `openingOperationId`. Fleet requires
   the same tuple and `PREPARED`, changes only the holder to `service:rentals`, records
   `TRANSFERRED` and increments controlVersion once. Assignment stays `ACTIVE`;
   vehicle stays `ASSIGNED`. No `VehicleReleased`/`VehicleAssigned` pair is emitted.
5. Rentals enters `IN_PROGRESS` only after both opening and transfer are confirmed.
   Reservations enters `CONSUMED` after confirming those same facts through its
   integration with Rentals and the Fleet receipt. Either service can recover a
   lost response through GET/replay. Fleet's receipt records Rentals' authenticated
   assertion of opening; Fleet does not operate or independently inspect the lock.
6. At ride completion, Rentals durably confirms physical closure and finalizes
   the ride before calling v3 release with its current assignment ETag and a stable
   `Idempotency-Key`. Fleet releases only that assignment. Pending withdrawal
   transitions directly to `WITHDRAWN`, otherwise to `AVAILABLE`, atomically.

Reservations-to-Rentals start/completion endpoints and device acknowledgements
still need owner-specific executable contracts. Their required facts and ordering
are specified here; this package does not invent an implemented RPC or accept
end-user assertions as evidence. Integration cannot be enabled before those
contracts and the device guarantees are verified.

## State and failure rules

| Handoff | Holder | Allowed next command | Release |
| --- | --- | --- | --- |
| No handoff | Reservations | Prepare | Reservations, with current ETag |
| `PREPARED` | Reservations | Rentals completes or conclusively aborts | Rejected for everyone; no timeout escape |
| `TRANSFERRED` | Rentals | No further handoff transition | Rentals, after physical closure |
| `ABORTED` | Reservations | No reopening or transfer | Reservations, after durable cancellation |

A withdrawal committed before preparation rejects preparation with 409. A withdrawal
after preparation is deferred: it cannot revoke an already issued opening right.
It does not change controlVersion or prevent completion of that prepared handoff.
Release subsequently applies the withdrawal without intermediate availability.

Unknown opening outcome, timeout or crashed Rentals worker means **keep PREPARED**,
keep exclusion and reconcile/alert. Do not mark the ride FAILED or abort merely
because a timer elapsed. An abort is sent only by Rentals after durably establishing
`NOT_OPENED_FINAL`: either no command was dispatched and future dispatch is fenced,
or the device has irreversibly rejected/cancelled that exact openingOperationId.
The device must never later execute it. A negative poll, HTTP timeout, or absence
of an acknowledgement is not this proof. If the device cannot guarantee this,
automatic abort is unavailable; retain the block for manual reconciliation.
After abort, Reservations cancels and releases; abort itself never releases.

Completion and abort compete under the same lock/version: one wins; the other
gets 409 for a terminal contradictory phase. A stale release cannot win while
PREPARED. After transfer it is rejected as the former holder (403). After abort,
a stale Reservations ETag fails (412); reconciliation must deliberately read and
use the current version. An old released operation never affects a new assignment.

## Authentication, retries and errors

Keep the existing token issuer, audience `fleet`, subject_type and service IDs.
Proposed scopes are `fleet.handoff` for Reservations and `fleet.start` for Rentals;
neither is granted to people. `fleet.release` remains required for release.
GET handoff permits either named participant with its respective new scope,
including after transfer/abort/release. GET assignment control requires its current
holder with `fleet.handoff`, `fleet.start` or `fleet.release` as appropriate.
Revocation applies to every replay. The source's receipt access after transfer
does not allow source access to the target's assignment operations.

Preparation, completion and abort use their resource URI as idempotency identity;
no extra key is required. Release uses `(actor, Idempotency-Key)` as well as the
target operation. Persist normalized input, original If-Match, response body,
status and ETag in the same transaction as the mutation. Identical replay returns
the **original successful receipt**, even after later release; use GET for current
state. GET handoff returns its terminal transition receipt, not live availability.
Reusing an identity with different input or If-Match is 409. No successful receipt
exists for rejected requests; read/reconcile before retrying them.

Evaluate authentication/operation permission first (401/403), structural validation
(400, or missing If-Match 428), and participant/receipt identity. An authorized
identical successful replay precedes live version checks. For a first execution,
require current holder/participant (403), known resource (404), permitted phase
and binding (409), then matching If-Match (412), followed by eligibility (409).
Former holders cannot replay successful release after a transfer: such a history
cannot exist because a released assignment cannot transfer. A successful old
release replay stays terminal and cannot touch a later assignment.

Weak, wildcard or multiple If-Match values are invalid (400). Transient storage
failure is 503 with Retry-After; commit outcome may be unknown, so query/replay
the same intent. Errors use Problem Details. No success is returned before the
transaction commits. Retain receipts indefinitely in this increment; retention
policy changes require replay-safety analysis.

## Events and persistence

Each effective handoff transition appends a private audit record and the proposed
`AssignmentHandoffChanged.v1` fact to the Outbox in the same transaction as assignment
control. Its aggregate is the assignment and `controlVersion` orders these facts;
gaps can include a release, so consumers reconcile rather than invent transitions.
Existing vehicle schemas, event names and asset versions are unchanged by handoff.
Release still publishes the existing vehicle event and increments vehicle version.
For the new event, `subject` equals `data.operationId`, `correlationid` equals
`data.handoffId`, and `time` is the recorded transition instant in UTC. These
cross-field equalities are producer/consumer obligations beyond JSON Schema.
The new event excludes user identity, service credentials and physical evidence.
It never authorizes opening or release; consumers use the authoritative APIs.
Analytics/broker failure cannot block committed assignment control.

Implementation needs durable binding/receipt uniqueness and lock ordering shared
with claim, release and maintenance. Domain/application rules remain independent
of Spring/JDBC; adapters enforce atomic persistence per ADR-16. No remote call
is made while holding Fleet database locks. V9 and V10 add assignment control, receipts and assignment events. See the implementation notes for the transaction boundary.

## Migration and consumer work

Do not enable preparation on a store reachable by an old v2 release writer. A new
route alone does not fence an old binary. Use a coordinated cutover for the entire Fleet API. After activation, every Fleet
operation uses `/api/v3/fleet`; v1/v2 routes and aliases are disabled. Keep exactly
one active major version per environment, including inventory/read operations.

1. Identity: add the proposed scopes to the exact service allowlists and issue
   fresh tokens. Existing claims/roles remain unchanged. Current tokens do not
   already grant these permissions.
2. Fleet: migrate control versions and receipts; reconcile legacy holderless active
   assignments. Pause incoming Fleet traffic, stop/drain all old replicas and queued
   assignment commands, migrate data, update all consumers and then start v3 replicas.
   Do not overlap old writers with F11 data. Disable all v1/v2 routes, including read
   and inventory aliases. The complete OpenAPI includes claim: preserve current-state
   replay, add AssignmentControl and its ETag, and initialize controlVersion to 0.
3. Reservations: implement durable STARTING and release-intent exclusion, v3
   control/release client and handoff recovery. Its existing v1 public contract
   and event names stay unchanged. STARTING/CONSUMED are currently reserved states.
4. Rentals: replace the demo gateway with real start authorization, durable physical
   outcomes, completion/abort and v3 release; preserve its demo API until its own
   versioned migration is defined. Never map `PREPARED` to a successful ride.
5. Consumers: bind the new event explicitly and validate its own schema. The
   `fleet.pilot` queue binds `urbanmove.fleet.*.v1` in `RabbitEvents`. The updated
   PilotInbox dispatches handoff events to their own schema. Older consumers reject them. Before publication,
   replace that wildcard with explicit vehicle-type bindings (remove the persisted
   wildcard binding from the broker, not just from code), or deploy a dispatcher
   that selects the correct schema. Apply this check to every existing wildcard
   subscriber. Prove DLQ/replay behavior and that old consumers still process vehicle
   events without quarantining valid handoff facts.
6. Enable only after the [acceptance suite](acceptance.md) passes with the three
   real services. Roll back by disabling new starts and draining/reconciling all
   PREPARED and transferred active assignments with capable binaries. Never restore
   an old writer against live F11 data or remove the receipt/control data.

No deployment date or team approval is implied. Fleet owns this source; Reservations,
Rentals and Identity owners review their consumer obligations before implementation.
Local contract validation establishes syntax/examples only, not runtime guarantees.

## Local verification

On 2026-12-29, from the repository root:

```powershell
./applications/mvnw.cmd -o -B -ntp -f applications/pom.xml -pl services/fleet '-Dtest=FleetHandoffContractTest,FleetContractTest' test
```

Observed: **7 tests passed, zero failures/errors/skips** (4 draft checks and 3
existing contract checks). The draft checks cover references, mutation preconditions,
8 valid examples, 14 invalid examples, historical replay and event schema isolation.
OpenAPI also passed `openapi-spec-validator` 0.7.2; the event schema and AsyncAPI
example passed Draft 7 validation. Relative links were checked and `git diff --check`
reported no whitespace errors. Dependencies must be cached for the offline command.

An independent read-only review identified the existing wildcard subscription,
handoff UUID uniqueness and contradictory response shapes. The proposal and
negative fixtures were corrected, then the checks above were rerun. No runtime,
database concurrency, real-service integration, remote CI or deployment was tested
for F11. The [acceptance scenarios](acceptance.md) remain pending implementation.

## Single-version implementation and consumer rollout

The complete draft has 17 operations. Unchanged operations keep their operation IDs,
permissions, payloads and business behavior; only their base route moves to v3.
Assignment GET/release use the proposed control contract; claim keeps current-state
replay. Events retain their independent versions.

Reuse existing controllers, application services, domain rules and persistence adapters.
Change the shared route configuration and specification assembly once; extend the
assignment use cases for F11. Do not copy controllers/services into v2/v3 packages,
run parallel implementations, or introduce a version router. The draft's documentation
of existing operations is a contract snapshot, not another runtime implementation.
When implemented, promote it to the single runtime specification and retire the old
assembly rather than maintaining two independently editable runtime contracts.

| Consumer/configuration | Coordinated update and required check |
| --- | --- |
| Reservations | v3 claim/control/handoff/release client; current-state claim replay and historical command receipts; expiry/start races |
| Rentals | Real gateway, preparation receipt, opening outcomes, completion/abort and versioned release; no fallback to demo or v2 |
| User, maintenance and administration clients | Replace Fleet base URL for catalog/inventory/history/purchases and withdrawal/return; verify scopes and unchanged payloads |
| Identity | Issue new F11 scopes; retain existing scopes for unchanged operations |
| Automation, integration/chaos tests, Compose, proxies and monitoring | Inventory every Fleet URL, route and specification link; update to v3 and verify health, authorization, retries and routing |
| Event subscribers | Independent schema/binding migration described above; HTTP version does not rename existing events |

Before the cutover, inventory actual callers and configuration with repository searches
and deployment access logs; mark consumers as implemented, demo or planned. No claim
is made that all listed clients currently call Fleet. Record owner, revision, URL and
verification result for each. Stop activation if an unconverted caller remains.
Run smoke checks for all 17 operations and confirm v1/v2 routes are unavailable before
resuming traffic. A maintenance window is acceptable; indefinite dual-version support
is not part of this design. Rollback is a coordinated rollback of consumers and Fleet,
only after safely draining/reconciling F11 data as described above.

Draft.2 validation: the complete 17-operation OpenAPI passed formal validation. Contract tests normalize OpenAPI 3.0 nullable semantics before Draft 7 example validation, preserving existing catalog examples. The coordinated migration now covers every Fleet consumer and route; no runtime implementation or duplicate version-specific code is introduced.

Pre-merge review corrected shared OpenAPI component collisions: inherited vehicle ETags and error schemas now remain separate from assignment control. GET of RETIRED vehicles explicitly retains fleet.inventory, and event gap reconciliation requires an authorized participant. Local regression checks: 8 tests passed (5 proposal checks and 3 existing checks); complete OpenAPI validated again. These checks do not implement or demonstrate F11 runtime behavior.
