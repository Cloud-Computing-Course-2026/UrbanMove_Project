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

## Explicit boundaries

This increment is not wired into the live application. The existing v2 runtime
continues unchanged; no v3 endpoint is enabled and no migration is applied. These
domain decisions alone do not provide database locking or crash recovery.

An application transaction must load current state under the shared assignment
and vehicle locks, apply the decision, and atomically persist control, receipts,
audit and Outbox. A storage adapter must enforce global uniqueness of the handoff,
reservation, ride and opening IDs. Durable release-key replay is deliberately an
application responsibility: resolve a successful same-key receipt before invoking
the first-execution release decision. Reconstituting domain state from persistent
records is part of that next increment, not a feature demonstrated here.

## Remaining increments

1. Application orchestration, state reconstitution, persistence port and PostgreSQL
   migration: durable control/receipts, binding uniqueness and lock ordering shared
   with claim, release and maintenance. Prove transaction rollback and concurrency.
2. Audit and transactional Outbox for handoff facts, with safe broker bindings or
   schema dispatch for existing subscribers. Prove retries and duplicate delivery.
3. Implement all v3 routes using existing controllers/services where applicable;
   add handoff endpoints, strict request/precondition validation and permissions.
   Promote the complete contract as the single runtime specification.
4. Update Identity allowlists and actual consumers/automation. Execute the coordinated
   single-version cutover only after integration prerequisites pass.
5. Implement owner-specific start contracts and durable coordination in Reservations
   and Rentals, with real device outcome guarantees. Verify the distributed expiry,
   cancellation, opening and recovery scenarios with both services.

No story is marked Done by this increment. The [acceptance matrix](acceptance.md)
remains the integration completion criteria; pure domain tests cannot establish
multi-replica exclusion, restart recovery or physical opening safety.

## Verification observed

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
