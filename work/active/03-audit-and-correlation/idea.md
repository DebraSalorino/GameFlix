# Audit log and correlation id

## Goal
Give every request a correlation id and every service an append-only audit log, so later runs
can record administrator and security actions (REQ-ADM-024; REQ-CMP-009, 010). SPEC-R2
section 3.2.

## Who it is for
Administrators reviewing what happened; later runs that call `AuditService.record`.

## Behavior
- The frontend adds `X-Correlation-Id: <random UUID>` and `X-Forwarded-For: <browser address>`
  to every call it makes to a service. A service that receives none creates its own id.
- Each service has an `audit_log` table (migration V2) with the columns in SPEC-R2 section 3.2
  and an `AuditService.record(actor, action, resourceType, resourceId, outcome, before, after)`.
- Example: `record(admin 1, "GAME_UPDATED", "GAME", "7", SUCCESS, {"title":"Old"},
  {"title":"New"})` stores one row whose `correlation_id` and `source_ip` match the request
  headers.
- `GET /api/v1/admin/audit?page=0&size=50` in each service, ADMIN only, newest first.
- Failure cases: a USER token gets 403; no token gets 401; the repository has no update or
  delete method and every column is `updatable = false`.
- `before_json` and `after_json` never contain a password, hash or token.

## Out of scope
Calling `record` from features that do not exist yet. The administrator page (run 22).
Database-level permissions on the table (D-73, technical debt).

## Constraints
No new dependency. JSON is written with the service's Jackson mapper. One small filter or
interceptor per service reads the two headers. Auth forwards both headers on its own outgoing
calls once it has any.

## Depends on
02-flyway.

## Done when
1. `scripts/verify.sh` passes.
2. A Mockito test per service proves `record` saves every field, including the correlation id.
3. A test per service proves the repository type declares no method that updates or deletes.
4. A web-slice test per service proves `GET /api/v1/admin/audit` is 403 for USER and 200 for
   ADMIN.
5. A frontend test proves outgoing calls carry both headers.
6. `flow-check.sh` gains a check that a service response to the frontend flow still succeeds
   with the headers present, and still passes.
