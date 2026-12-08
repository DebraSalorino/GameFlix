# subscription-service

GameFlix plans, simulated checkout, the subscription lifecycle and the play access decision
(docs/SPEC.md section 7; release 2: docs/SPEC-R2.md section 7). Spring Boot 4.1.1, Java 21,
port **8083**, package `com.gameflix.subscription`, MySQL schema `subscription`. Calls the
Catalog Service for each game's access rules (cached for 60 seconds, run 19) and to record a play
in the profile's history (run 18).

| Endpoint | Access |
|---|---|
| `GET /api/v1/plans` | public (currency from the token's region if a token is sent) |
| `POST /api/v1/subscriptions/checkout` | token |
| `POST /api/v1/subscriptions/{id}/payment-confirmation` | token, owner only |
| `GET /api/v1/subscriptions/current` | token (status, period end, grace, pending change; run 15) |
| `POST /api/v1/subscriptions/current/cancel` | token (access until the period ends; run 15) |
| `PUT /api/v1/subscriptions/current/simulated-payment-method` | token (OK or FAILING, simulation only; run 16) |
| `POST /api/v1/subscriptions/current/payment-recovery` | token (pays a GRACE or PAST_DUE subscription; run 16) |
| `GET .../current/upgrade-quote`, `POST .../current/upgrade` | token (prorated upgrade now; run 17) |
| `PUT` and `DELETE /api/v1/subscriptions/current/pending-change` | token (downgrade at the next renewal; run 17) |
| `GET /api/v1/subscriptions/invoices` | token (billing history; run 15) |
| `POST /api/v1/sessions` | token with a selected profile (the access decision, including overrides) |
| `GET /api/v1/sessions`, `DELETE /api/v1/sessions` | token (list, or end all of the caller's sessions) |
| `POST /api/v1/sessions/{id}/heartbeat` | token, owner only (keeps the session alive and re-checks access; run 18) |
| `DELETE /api/v1/sessions/{id}` | token, owner only |
| `GET /api/v1/me/export` | token (Auth, for a data export; run 23) |
| `/api/v1/internal/users/{userId}/...` | SERVICE token only (Auth's account-deletion job: renewing check, data deletion; run 24) |
| `/api/v1/admin/accounts/{userId}/subscription`, `/api/v1/admin/overrides` | ADMIN (view, cancel, overrides; run 21) |
| `GET /api/v1/admin/audit?page=&size=` | ADMIN (this service's audit log, newest first; run 03) |
| `GET /actuator/health` | public |

The full list, with request and response shapes, is `docs/api/subscription.openapi.json`. Every
response echoes or creates an `X-Correlation-Id`.

`LifecycleJob` runs every `GAMEFLIX_JOBS_INTERVAL_SECONDS` (when `gameflix.jobs.enabled` is
true): renewals (a FAILING simulated card enters a 7-day GRACE, then PAST_DUE), cancellations
and downgrades due at the period end, and play sessions with no heartbeat for
`SESSION_STALE_SECONDS`, closed as STALE. `scripts/demo-time-travel.sh` moves the dates for a
demo (`docs/RUNBOOK.md`).

## Run the tests (no database needed)
```bash
./mvnw test
```
240 tests in the final run 28 verify (`docs/TEST_REPORT.md`), with a fixed `Clock` for the
lifecycle rules. `./mvnw verify` also runs them; `scripts/verify.sh quick` from the root runs all
four modules.

## Run the service locally
Start MySQL from the repository root (`docker compose up -d mysql`) and the Catalog Service,
then from the root:
```bash
scripts/with-env.sh subscription ./mvnw spring-boot:run
```
Environment variables: `SPRING_DATASOURCE_URL` (optional; default `localhost:3307/subscription`),
`MYSQL_USER`, `MYSQL_PASSWORD`, `JWT_SECRET` (same as Auth), `JWT_KEY_ID` (default `k1`),
`JWT_PREVIOUS_SECRET` and `JWT_PREVIOUS_KEY_ID` (key rotation only, `docs/RUNBOOK.md`),
`CATALOG_BASE_URL` (default `http://localhost:8082`), `SESSION_STALE_SECONDS` (default 180),
`ENTITLEMENT_CACHE_SECONDS` (access-rules cache, default 60; 0 turns it off),
`GAMEFLIX_JOBS_ENABLED` (default `true`), `GAMEFLIX_JOBS_INTERVAL_SECONDS` (default 60;
`scripts/make-env.sh` writes 5 for the Compose stack).

Flyway creates the tables from `src/main/resources/db/migration` (`V1__init.sql` onward) and
Hibernate only validates them (ADR-005); `schema.sql` documents the result. `DataSeeder` adds the
three plans and the region currencies to an empty database.

## API contract (run 25)
`docs/api/subscription.openapi.json` lists every path and method of this service. `ApiContractTest`
fails the build when a controller and the file disagree, so change both in the same commit
(`docs/walkthroughs/api-contract.md`).
