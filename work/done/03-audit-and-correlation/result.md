# Result: 03-audit-and-correlation

**Status:** done · SPEC-R2 3.2; REQ-ADM-024; REQ-CMP-009, 010; D-73, D-81

## What was built
- Per service (auth, catalog, subscription): `V2__audit_log.sql`, `AuditLogEntry` (every column
  `updatable = false`), `AuditLogRepository` (bare `Repository`: `save` + newest-first page only),
  `AuditService.record` (actor, action, resource, outcome, before/after JSON; refuses secrets at any
  depth), `AuditController` `GET /api/v1/admin/audit` (ADMIN, page/size 0..,1..50), `CorrelationIdFilter`
  (first filter; validated id and source address; echoes `X-Correlation-Id`).
- Auth: `/api/v1/admin/**` → ADMIN with a role converter; a `Clock` bean.
- Frontend: `CorrelationHeadersInterceptor` on all three clients (one id per browser request).
- `flow-check.sh`: 9 correlation checks (echo, create, commas-only header) → 55 checks.
- Tests: 54 → 0.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 55 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 18 passed, 0 failed, 0 skipped`.

## Known gaps
- Append-only only in code (TD-11); `X-Forwarded-For` is trusted from any direct caller (TD-12);
  Subscription → Catalog calls do not forward the headers (TD-13). Nothing calls `record` yet.

## Other ideas (not built)
- Put the correlation id into the log pattern (MDC) so log lines and audit rows can be matched.
