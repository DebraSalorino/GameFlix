# Spec: 22-audit-viewer

SPEC-R2 3.2 and 8.3 (`/admin/audit`); REQ-ADM-024. Web only: the three services already serve
`GET /api/v1/admin/audit?page=&size=` (ADMIN only, newest first, size at most 50). Every criterion
traces to `idea.md`.

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| dto | `AuditEntry(Long id, Instant occurredAt, Long actorUserId, String actorRole, String action, String resourceType, String resourceId, String outcome, String sourceIp, String correlationId, String beforeJson, String afterJson)` (the services' JSON); `AuditPage(List<AuditEntry> content, int page, int size, long totalElements, int totalPages)`; `AuditRow(String service, AuditEntry entry, boolean sameRequestAsPrevious)` (service is "Auth", "Catalog" or "Subscription"; `sameRequestAsPrevious` true when the row's correlation id is not null and equals the row just above it). |
| `AuthClient`, `CatalogClient`, `SubscriptionClient` | each adds `AuditPage adminAudit(String token, int page)`: `GET /api/v1/admin/audit?page={page}&size=50`. |
| `AuditLogMerger` (`@Component`) | `List<AuditRow> merge(Map<String, List<AuditEntry>> entriesByService, int page, int pageSize)`: all entries of all services, newest first (`occurredAt` descending; equal times: service name, then id descending), the slice `[page * pageSize, page * pageSize + pageSize)` (empty past the end), with `sameRequestAsPrevious` set within the slice. |
| `AdminAuditPageController` (`@Controller`) | Constructor `AdminAuditPageController(AuthClient authClient, CatalogClient catalogClient, SubscriptionClient subscriptionClient, AuditLogMerger auditLogMerger, TokenCookie tokenCookie)`. Behind `AdminInterceptor` (USER → 404). `GET /admin/audit?service=&page=` (`service` one of `all` (default), `auth`, `catalog`, `subscription`; any other value is `all`; `page` from 0, default 0, a negative value is 0). One service: that service's `page`. All: pages 0 to `page` of each service (so the merged page is exact; a service stops at its first empty page), merged by `AuditLogMerger`. A service that cannot be reached (`ResourceAccessException` or a 5xx `HttpServerErrorException`) is left out and named in `missingServices` (for example `["Catalog"]`). Model: `rows`, `service`, `page`, `hasNext` (more rows exist after this page in the services that answered), `missingServices`. Template `admin/audit`. |
| Template `admin/audit.html` | A GET form with a labelled `service` select (All services, Auth, Catalog, Subscription) and a submit button; a notice "Not shown: {names} could not be reached." when `missingServices` is not empty; a table (caption, `scope="col"` headers): time (UTC), service, actor (role and id, or "system"), action, resource (type and id), outcome, source address, correlation id, before, after (`th:text`, so escaped); a row with `sameRequestAsPrevious` has the class `audit-same-request` and the text "same request" next to its correlation id; "Newer" / "Older" links keeping the filter; landmarks; no JavaScript. `admin/index.html` links to `/admin/audit`. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Rows from the three services are merged newest first, 50 per page, and page 1 is exactly rows 51 to 100 of the merged list. | Behavior; Done 2 |
| AC-2 | The filter shows one service only. | Behavior |
| AC-3 | Rows sharing a correlation id with the row above are marked "same request". | Behavior |
| AC-4 | One service unreachable → the page shows the others and names the missing one. | Behavior; Done 3 |
| AC-5 | A USER gets the 404 page; before/after text is escaped; no JavaScript. | Behavior; Constraints; Done 4 |
| AC-6 | `flow-check.sh`: after the administrator steps, `/admin/audit` contains `GAME_CREATED` and `OVERRIDE_CREATED`; `scripts/verify.sh` passes. | Done 1, 5 |
