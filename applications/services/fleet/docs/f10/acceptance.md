# F10 acceptance scenarios

These are acceptance checks for [US-17 #41](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/41)
and [F10 #91](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/91).
The criteria column identifies the checklist positions in #91.
The [decision integration test](../../e2e/relocation_decisions.py) exercises
decisions, START, cancellation without evidence, reconciliation at origin and replay
with real service credentials and synthetic station inputs. It also checks
that a premature COMPLETE retains the assignment until Stations processes
arrival, then verifies settlement at destination and idempotent replay.
[Proposal tests](../../src/test/java/com/urbanmove/fleet/RelocationProposalTest.java)
exercise concurrent submissions, decision retries and a reservation winning
during station preparation using PostgreSQL and a test double for Stations.
They also cover destination settlement, lost replies, both reconciliation
outcomes and replay after reassignment.
These checks do not prove the full demand path, multi-replica recovery or
physical movement scenarios.

| ID | Criteria | Given / when | Required observation |
| --- | --- | --- | --- |
| F10-01 | 1 | Validate the proposed HTTP and event contracts, then try missing permissions and a proposal-only client attempting to accept or start an order. | Examples conform. Unauthorized commands have no effects. Services exchange data only through their contracts. |
| F10-02 | 2, 5 | Feed demand and availability observations into Analytics for one eligible route. Run the scheduled proposal function twice over the same window, losing the first response. | Exactly one PENDING proposal and no assignment. Trace the decision back to the computed demand window. An ineligible window produces no proposal. Covers ADR-24 RP-REC-01. |
| F10-03 | 2, 5 | Accept the proposal from F10-02 and repeat the decision after a restart. Separately reject another proposal and attempt to accept it later. | One ACCEPTED proposal, one RESERVED order with orderId equal to proposalId, vehicle, origin, destination and responsible operator. One RelocationOrderCreated. The REJECTED proposal never creates an order. |
| F10-04 | 2, 3, 5 | Race two acceptances for different proposals and an F04 claim on the same AVAILABLE vehicle across replicas. Repeat with an active F11 handoff. | At most one winner and exactly one active assignment. An existing handoff prevents relocation. A winning transfer order holds ASSIGNED under service:fleet. Reservations and Rentals cannot release or transfer it. |
| F10-05 | 3, 5 | START a RESERVED order. Repeat START, try another transfer, retire the vehicle and query F12 for its zone. | One transition to IN_TRANSIT. No competing assignment, transfer or retirement. Fresh F12 results exclude the vehicle until release. |
| F10-06 | 3, 4, 5 | COMPLETE with matching destination evidence, lose the response, claim the vehicle again and replay the old closure. | One COMPLETED order, one RelocationOrderCompleted and one release of the original assignment. The new claim survives. Station occupancy changes only once. |
| F10-07 | 3, 4 | CANCEL with confirmed origin. In a separate run, cancel in transit with uncertain location and retry after restart. | Confirmed return permits CANCELLED. Uncertainty leaves RECONCILING with the assignment held. No timeout or late message can free it. |
| F10-08 | 4, 5 | RECONCILE with mismatched station evidence, then separately with confirmed destination or confirmed origin. | Mismatched evidence never releases the vehicle. Confirmed destination yields COMPLETED and confirmed origin yields CANCELLED. Only the matching current assignment is released. |
| F10-09 | 5 | Fail the local outbox write, then retry. Stop the broker after commit, restart delivery and redeliver the terminal event. | Rollback leaves no partial order, history or assignment. Recovery preserves event identity. F06 history, final availability and the downstream relocation count agree with one effective transition per version. |

Use PostgreSQL and separate Fleet replicas for races, RabbitMQ for delivery
recovery and real producer/consumer services for the end-to-end demand path.
Record the input window, proposal and order IDs, observed versions, station
evidence, final vehicle state and deduplicated event counts. Label isolated
fixtures separately. A direct proposal fixture cannot satisfy F10-02.
