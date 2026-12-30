# F11 implementation progress

Branch: `feature/fleet-f11-implementation`, based on merged contract revision
`88addef` in `develop`. Scope: start implementation of US-05/F11 against the
[complete v3 contract](README.md), preserving ADR-14 and ADR-16.

## First increment: domain decisions

`domain/AssignmentControl.java` implements immutable decisions for preparation,
transfer, definitive abort and release. It reuses the existing `Fleet.Assignment`
and `Fleet.Vehicle` values, including the existing withdrawal-aware release rule.
It does not create version-specific controllers or duplicate the running service.

- Preparation requires the Reservations holder, current assignment version and an
  assigned vehicle without withdrawal or relocation. It preserves the assignment.
- PREPARED prevents release regardless of elapsed time. Only Rentals may assert
  OPENED or NOT_OPENED_FINAL for the bound opening intent.
- Transfer changes the holder to Rentals; abort retains Reservations. Both are
  terminal handoff decisions. The vehicle remains occupied until explicit release.
- Preparation and resolution retain original input preconditions and historical
  receipts. Identical replay returns the original receipt without changing state.
- First release requires current holder and version, and delegates vehicle release
  to the existing domain rule. An already released assignment cannot affect a
  later assignment on that vehicle.

The model accepts a supplied instant; it does not infer a physical result from
time. It checks service identity, not token validity or scopes. HTTP adapters must
authenticate and authorize every call, including successful receipt replays.

## Second increment — durable Fleet decisions

The internal Handoffs application service uses the same FleetStore transaction,
operation lock and vehicle lock as claim and release. JdbcHandoffStore locks the
assignment row and reconstructs control from the current holder, release timestamp,
version and immutable receipts. Every call reloads committed data. The participant
and scope checks at the HTTP boundary still require the v3 adapter.

V9 assigns version zero to existing active assignments and one to previously
released assignments. It preserves unknown holders for explicit reconciliation.
Each binding is unique by assignment, handoff, public reservation, ride and opening
intent. Each receipt records the actor, phase, time and input/output versions.
The phase fixes the response status and the assignment/version pair fixes its ETag.
Release keys are unique per actor. Replays use the immutable terminal assignment
and its recorded result version. Competing key reuse rolls back the losing write.

V10 allows exactly one aggregate per Outbox row. A handoff event references its
audit receipt by assignment and control version. Vehicle changes retain their
existing history and version sequence. The pilot validates and deduplicates
handoff messages separately without changing vehicle projections.

Only the internal use cases are wired. The existing HTTP API stays on v2.
This build refuses legacy release for assignments that entered handoff.
Drain all older writers before activation because they lack this guard.
Keep production handoff disabled until the single-version migration and
physical outcome prerequisites in the [contract](README.md) are met.

## Remaining increments

1. Implement all v3 routes using existing controllers/services where applicable;
   add handoff endpoints, strict request/precondition validation and permissions.
   Promote the complete contract as the single runtime specification.
2. Update Identity allowlists and actual consumers/automation. Execute the coordinated
   single-version cutover only after integration prerequisites pass.
3. Implement owner-specific start contracts and durable coordination in Reservations
   and Rentals, with real device outcome guarantees. Verify the distributed expiry,
   cancellation, opening and recovery scenarios with both services.

No story is marked Done by this increment. The [acceptance matrix](acceptance.md)
remains the integration completion criteria; pure domain tests cannot establish
multi-replica exclusion, restart recovery or physical opening safety.

## First increment verification

On 2026-12-29, from the repository root with JDK 21:

```powershell
./applications/mvnw.cmd -o -B -ntp -f applications/pom.xml -pl services/fleet '-Dtest=AssignmentControlTest,VehicleTest,PurchaseTest,FleetServiceTest,CatalogQueryTest,FleetArchitectureTest,FleetContractTest,FleetHandoffContractTest' test
```

Result: **46 tests passed, zero failures, errors or skips**, including 13 new
AssignmentControl tests and the existing domain/application, ArchUnit and contract
checks. The first sandboxed invocation stalled at Mockito initialization and was
interrupted; the same command completed outside that isolation. No assertions or
test expectations were relaxed. An independent read-only review found no blocking
defect in this bounded decision model.

No PostgreSQL, broker, HTTP v3, cross-replica, restart or real-service integration
test was run for this increment. The supplied vehicle snapshots and service actors
in the new tests are synthetic inputs, not evidence from deployed services.

## Second increment verification

On 2026-12-30, using disposable PostgreSQL 17 and RabbitMQ 4 instances with
the [Fleet test settings](../../README.md#pruebas-con-postgresql-real), from the repository root:

```powershell
./applications/mvnw.cmd -o -B -ntp -f applications/pom.xml -pl services/fleet verify
```

115 passed, zero failures, errors or skips. Eleven persistence tests cover
preparation versus release, transfer versus abort, concurrent key reuse,
historical replay after reassignment, deferred withdrawal, binding uniqueness,
legacy release rejection and injected Outbox and receipt failures. Flyway tests
upgrade existing schemas through V10. The RabbitMQ suite includes wildcard
delivery of a handoff and duplicate processing without a vehicle projection change.

Concurrency used separate transactions in one JVM. Replays reload PostgreSQL
records. Separate service replicas, process restarts, HTTP v3 and end-to-end
Reservations/Rentals coordination remain unverified.
