# F11 acceptance scenarios

These are required future behavior, not passing integration results. Trace to
[US-05](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/7),
US-07, US-08 and ADR-14 criteria 1–5. Contract checks cover schemas and examples;
database races require PostgreSQL and separate Fleet replicas. Distributed cases
require real Reservations/Rentals and a device adapter with documented guarantees.

| ID | Scenario | Required observation |
| --- | --- | --- |
| F11-01 | Normal prepare, opening confirmation, complete | Same operationId/vehicleId; ACTIVE/ASSIGNED throughout; holder changes once; one receipt/outbox fact per transition; no release/reclaim pair |
| F11-02 | Lose each successful HTTP response, restart caller and Fleet, retry via another replica | Original status/body/ETag recovered; no extra controlVersion or event; GET distinguishes current control from historical receipt |
| F11-03 | Repeat preparation after completion and release | Original PREPARED receipt replays; GET receipt is TRANSFERRED; GET assignment is RELEASED for its holder; no new opening or acquisition |
| F11-04 | Reuse handoff/key with another operation, vehicle, reservation, ride, opening ID, body or If-Match | 409 with no writes; malformed input 400; absent precondition 428; unrelated new stale precondition 412 |
| F11-05 | Two prepares, or prepare against a current release, across replicas | One winner; release winner prevents preparation/opening; preparation winner prevents release and reallocation |
| F11-06 | Delayed release before/after opening and transfer | PREPARED gives 409, former holder after transfer gives 403; assignment stays active and vehicle assigned |
| F11-07 | Start versus expiry before, exactly at and after expiresAt; repeated scheduler and cancellation | Reservations conditional transition has one winner; equality favors expiry; no release intent can coexist with STARTING; loser does not authorize opening |
| F11-08 | Withdrawal versus preparation in either order | Withdrawal first rejects preparation; preparation first permits deferred withdrawal and completion; final release goes directly WITHDRAWN |
| F11-09 | Opening result unknown, no response, reboot, delayed positive acknowledgement | Keep PREPARED and exclusion; no timer abort/release, no FAILED-with-use; recover same openingOperationId |
| F11-10 | Confirm NOT_OPENED_FINAL, abort, cancel and release | ABORTED receipt; abort alone retains assignment; stale version release fails; current release succeeds; device cannot execute delayed opening |
| F11-11 | Concurrent completion/abort with same preparation ETag | One terminal result; contradictory action 409; no transfer after ABORTED, no abort after TRANSFERRED |
| F11-12 | Competing opening workers or start with another ride/assignment | One durable opening intent; bindings cannot be reused; no opening after terminal abort or merely from a replayed PREPARED receipt |
| F11-13 | Missing/expired/wrong audience token; wrong service/person; removed scope on replay | 401/403 before mutation or receipt disclosure; source can read its handoff after transfer but cannot release/query target assignment |
| F11-14 | Fleet outage before/after commit; broker/analytics outage; audit/outbox write failure | Same-intent recovery; no HTTP success on rollback; broker does not block local mutation; no lost committed fact |
| F11-15 | Release after ride closure, duplicate release, then a different assignment and old retry | One release and vehicle event; old retry preserves original receipt and does not release the new assignment |
| F11-16 | Events duplicated, reordered, invalid, replayed from DLQ; publish alongside existing vehicle events through real RabbitMQ | Deduplicate source/id; never regress controlVersion or drive availability; reject invalid schema; identity preserved on retry; persisted `fleet.pilot` wildcard binding is removed/replaced or dispatcher upgraded, so valid handoff events never enter the vehicle-only validator/DLQ |
| F11-17 | Migration with old replicas and queued v2 commands | Cannot activate F11 until all old replicas/callers are drained and updated; all 17 v3 operations pass smoke checks; v1/v2 routes are unavailable, including inventory/read routes; no v2 bypass; legacy holderless records reconciled |
| F11-18 | Rollback requested with PREPARED or active transferred assignment | Block downgrade; retain capable reconciliation and data; evidence of safe drain before restoring old writers |

For each run record revision, contract version, participating binaries, database,
device acknowledgement/fencing assumptions, expected/observed results, omissions
and redacted evidence. Synthetic identities only. No mock-only run closes F11.
