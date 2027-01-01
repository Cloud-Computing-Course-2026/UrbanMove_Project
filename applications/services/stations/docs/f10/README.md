# F10 · Station evidence and capacity

**Stations API v1.0.0.** [OpenAPI](openapi.yaml) ·
[Fleet contract](../../../fleet/docs/f10/README.md) · [Decisions](../../../../../docs/adr/README.md)

Stations owns docking observations, occupancy and holds. Fleet owns orders
and vehicle exclusion (ADR-01, ADR-14, ADR-17). The existing Stations V1
table contains aggregate counts only. Adoption requires trusted vehicle-level
departure and docking observations with unique movement IDs, ordered versions
and UTC timestamps. A count, operator assertion, GPS point or F12 zone match
cannot attest docking. Missing or contradictory observations block proof.
No new public event or direct database access is proposed.

## Exchange

Only service `fleet_relocation` with audience `stations` and scope
`stations.relocation.manage` may call either operation. Authenticate the
issuer, signature, lifetime, audience and subject type on every attempt.
Operators send their existing Fleet request with a fresh UUID as evidenceId.
This identifies the requested proof. Only Stations can issue it. Fleet first
authorizes and checks the local transition, persists a serialized intent and
calls Stations outside its transaction. Use proposalId as orderId even before
acceptance. Use evidenceId as intentId, generating fresh internal UUIDs for
actions without an operator proof field. All subsequent actions reference the
original PREPARE intent as preparationId. Never reuse an ID for another action.

| Fleet step | Stations action and precondition | Effect |
| --- | --- | --- |
| ACCEPT before Fleet commit | PREPARE with distinct operational stations, confirmed vehicle at origin and free destination slot | Fence the origin docking and hold one destination slot. Return origin proof with preparationId equal to intentId. |
| Failed acceptance | ABORT_PREPARATION only after Fleet conclusively rules out local commit and departure | Release exactly the matching fence and unused hold. Never change occupancy. |
| START | Recheck current PREPARE proof before local commit. Persist AUTHORIZE_DEPARTURE for delivery after committed START. | Permit physical departure only on successful authorization. Keep the vehicle claimed while delivery is pending. |
| COMPLETE | SETTLE_DESTINATION with confirmed docking at destination after departure | Settle at destination. |
| CANCEL with evidence | SETTLE_ORIGIN with confirmed presence or return at origin | Revoke departure and settle at origin. |
| CANCEL without evidence | STOP_DEPARTURE on the current unsettled preparation | Revoke unused authorization and forbid future authorization. Preserve any observed departure, existing fence and outstanding hold during reconciliation. |
| RECONCILE | SETTLE_OBSERVED with authoritative final endpoint | Return stationId for the confirmed origin or destination. Fleet selects CANCELLED or COMPLETED accordingly. |

Stations serializes movements and settlement with the fence. Departure consumes
the authorization once and decrements origin occupancy once. A return needs a
free origin slot. A destination arrival consumes the reserved slot. Record each
physical docking once, even when it precedes the settlement request. Settlement
checks the current docking, releases unused capacity and permanently closes the
movement. An unmoved cancellation changes no count. Serialize capacity edits,
docking, departures and holds to preserve `0 <= occupied <= occupied + holds <= capacity`
for every station. Increment affected station versions on effective changes.
The receipt identifies the observed station and its version after the action,
plus destination version and whether the destination slot is still held.

## Replay and recovery

* Serialize by order and vehicle across replicas. At most one live preparation
  per order or vehicle. Competing PREPARE IDs return 409. A new preparation
  after confirmed abort gets a new fence. A stale abort can never free it.
  Fleet serializes decisions, START delivery and terminal commands, including
  recovery. Suppress undelivered departure authorization on cancellation.
  Before committing RECONCILING, confirm STOP_DEPARTURE serialized against
  departure and any in-flight authorization. A late authorization cannot
  reopen the gate. If departure already won, require actual endpoint proof.
* Atomically record effects and immutable receipts keyed by intent UUID.
  Identical authenticated PUT replays return 200 with the original 201 body,
  even after supersession. Changed target or body returns 409. GET returns
  the receipt and its current validity. Only the latest successful action on
  the current preparation is current. Abort invalidates the preparation.
  Verify order, vehicle, route, preparation, action, station and validity
  before acting. The hold cannot expire between verification and Fleet commit.
* On timeout or 503, GET by evidenceId or repeat the exact PUT. A 404 during
  recovery cannot establish failure of an in-flight call. Recover the durable
  Fleet intent and recheck local versions before commit. If F04 won the race,
  abort the matching unused preparation. If terminal settlement succeeded,
  finish the matching Fleet transition after restart. Never undo docking or
  release on timeout. Retain receipts across restarts without automatic expiry.
* Map malformed input to 400, invalid credentials to 401, forbidden subjects
  to 403, missing resources to 404, capacity or state conflicts to 409 and
  inconsistent route or evidence to 422. Unknown outcomes or unavailable
  observation sources give 503. Fleet treats internal credential failures as
  dependency failures and retains any active claim.

## Trusted observations

The internal input port `Relocations.observe` accepts only station-side
observations. Integration with a physical docking provider is pending.
There is deliberately no Fleet endpoint to fabricate evidence. Until an
occupied slot is bound to a vehicle, PREPARE for that vehicle returns 503.

* Bind a verified occupied slot using BASELINE, version 1 and no preparation.
  Migration V2 preserves V1 counts without inventing vehicle assignments.
* Send DEPARTURE at the origin after authorization and commit it before
  physical unlock. The gate must serialize this with STOP_DEPARTURE.
  An authorization receipt alone cannot establish that departure occurred.
* Send ARRIVAL at the confirmed endpoint. Each movement carries the current
  preparation ID, a unique movement ID, UTC observation time and consecutive
  vehicle version. Preserve all fields on retries. Reject reordered or
  conflicting facts. Never infer a return from loss of connectivity.

## Contract checks (ADR-13)

Replay the OpenAPI PREPARE example after losing its response. Expect the same
receipt and one hold. Change the vehicle under that intent and expect 409.
Set destination equal to origin on a fresh intent and expect 422. Race two
orders for the last slot and verify only one succeeds. Redeliver departure
and arrival after restart and verify each occupancy delta occurs once.
Exercise [Fleet scenarios F10-03 through F10-09](../../../fleet/docs/f10/acceptance.md)
with authoritative observations before claiming integration.
