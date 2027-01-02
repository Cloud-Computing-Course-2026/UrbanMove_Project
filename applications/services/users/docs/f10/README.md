# Identity 1.3.0 · F10 grants

Identity implements issuance. The [published OpenAPI](../../src/main/resources/static/openapi.yaml)
incorporates the grant overlay from PR #97. Stations and Fleet proposal
endpoints enforce their grants. Fleet enforces operator ownership for order commands. Analytics remains pending.
The published paths,
token format and existing accounts in the [token contract](../contrato-token.md)
remain unchanged. Identity owns issuance. Resource services authorize every
request, including retries, before reading business state.

| Workload | Basic client ID and JWT sub | Sole audience | Sole scope |
| --- | --- | --- | --- |
| Scheduled function reading Mobility | relocation_demand | analytics | analytics.relocation.read |
| Same function submitting a proposal | relocation_proposal | fleet | fleet.relocation.propose |
| Fleet coordinating occupancy | fleet_relocation | stations | stations.relocation.manage |

Set `RELOCATION_DEMAND_CLIENT_SECRET`, `RELOCATION_PROPOSAL_CLIENT_SECRET`
and `FLEET_RELOCATION_CLIENT_SECRET` independently. A blank value disables
only that client. Use distinct random secrets of at least 32 bytes. Identity
rejects short or reused F10 secrets and reserved client ID collisions at startup.
Use separate token caches keyed by client ID and audience.
Keep the existing `fleet` client exclusively for Geolocation. Never forward a
person's token or let request parameters select grants. The function can
neither decide nor command orders. Fleet cannot submit proposals using its
Stations credential. Do not expose service credentials to the operator UI.

Use existing POST /auth/token with HTTP Basic and form body
`grant_type=client_credentials`. Example 200 body for relocation_demand
(placeholder only, Cache-Control: no-store):

```json
{"access_token":"<JWT>","token_type":"Bearer","expires_in":900,"scope":"analytics.relocation.read"}
```

The decoded grant includes `"sub":"relocation_demand"`,
`"subject_type":"service"`, `"aud":["analytics"]` and the response scope.
Use the same mapping for each row. Reject missing or wrong grant_type with
400 and bad client credentials with 401 and the existing Basic challenge.
A retried token request can issue a fresh token with the same grant.
Never use a service refresh token.

Only ADMIN gains `fleet.relocate` in addition to existing scopes, via normal
user login or refresh. Preserve the user audience list, UUID subject and
`subject_type=user`. Fleet requires ADMIN and the scope. Acceptance binds
responsibleId to sub and only that user may command the order. No new grants
for USER, MAINTENANCE, Reservations or Rentals.

Apply existing issuer, HS256, lifetime and audience checks. Missing, invalid,
expired or wrong-audience tokens yield 401. Valid tokens with a disallowed
actor, role or missing scope yield 403. For example, the demand token at
Fleet yields 401 and the proposal token on the ADMIN proposal queue yields 403.
After expiry reacquire once and retry the same business request, preserving
IDs, body and preconditions. Never retry a 403 with broader credentials.

Roll out issuance first, verify the three isolated grants and unchanged F12
grant, then enable protected consumers after renewal of old user tokens
(default lifetime 900 seconds). Disable the scheduler before revoking grants.
Keep recovery credentials available until outstanding holds are settled.
