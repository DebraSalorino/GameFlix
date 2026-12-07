# Walkthrough: the audit viewer (run 22)

SPEC-R2 3.2, 8.3; REQ-ADM-024; D-103.

| Step | File · method | What happens |
|---|---|---|
| 1 | `AdminInterceptor.preHandle` | Not ADMIN → the 404 page (run 20). |
| 2 | `AdminAuditPageController.audit` | Reads `service` (unknown → all) and `page` (negative → 0). For one service it asks only that client for that page; for all it asks each client for pages 0 to N. |
| 3 | `AuthClient` / `CatalogClient` / `SubscriptionClient.adminAudit` | `GET /api/v1/admin/audit?page=&size=50` with the administrator's token; each service checks ADMIN again (E-7). |
| 4 | the same loop | A service that cannot be reached is skipped and its name goes into `missingServices`; the others are still shown. |
| 5 | `AuditLogMerger.merge` | All rows in one list labelled with their service; sorted newest first (ties: service name, then id); the page's 50 rows cut out; each row whose correlation id equals the row above is marked `sameRequestAsPrevious`. |
| 6 | `admin/audit.html` | Table with time, service, actor, action, resource, outcome, address, correlation id ("same request" badge), before and after as escaped text; Newer/Older links keep the filter. |

Why pages 0 to N: merged page N can contain rows from any of a service's first N + 1 pages, for
example when one service wrote every recent row. Fetching fewer would show the wrong rows.

Example: after the flow check, the first rows include Subscription's `OVERRIDE_CREATED` and
Catalog's `GAME_STATUS_CHANGED` / `GAME_CREATED`.

Tests: `AuditLogMergerTest`, `AdminAuditPagesWebTest`; flow check `check_admin_audit`.
