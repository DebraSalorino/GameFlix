# Spec: 03-audit-and-correlation

SPEC-R2 section 3.2; REQ-ADM-024; REQ-CMP-009, 010; D-73. Every criterion traces to `idea.md`.

## Contract (names the tests use)

The same set of classes in each of the three API services, in that service's base package
(`com.gameflix.auth`, `com.gameflix.catalog`, `com.gameflix.subscription`; records in `dto`):

| Type | Shape |
|---|---|
| `AuditOutcome` (enum) | `SUCCESS`, `DENIED` |
| `AuditActor` (record) | `AuditActor(Long userId, String role)`; `static AuditActor system()` → `(null, "SYSTEM")` |
| `AuditLogEntry` (`@Entity`, table `audit_log`) | Constructor `AuditLogEntry(Instant occurredAt, Long actorUserId, String actorRole, String action, String resourceType, String resourceId, AuditOutcome outcome, String sourceIp, String correlationId, String beforeJson, String afterJson)`; getters `getId()`, `getOccurredAt()`, `getActorUserId()`, `getActorRole()`, `getAction()`, `getResourceType()`, `getResourceId()`, `getOutcome()`, `getSourceIp()`, `getCorrelationId()`, `getBeforeJson()`, `getAfterJson()`. Every `@Column` has `updatable = false`. |
| `AuditLogRepository` | `extends org.springframework.data.repository.Repository<AuditLogEntry, Long>` (not `CrudRepository`/`JpaRepository`). Declares only `AuditLogEntry save(AuditLogEntry entry)` and `Page<AuditLogEntry> findAllByOrderByOccurredAtDescIdDesc(Pageable pageable)`. |
| `CorrelationIdFilter` | A servlet `OncePerRequestFilter` (`@Component`, runs first). Reads `X-Correlation-Id` (kept only if it matches `[A-Za-z0-9-]{1,64}`, else a new random UUID) and the source address (first entry of `X-Forwarded-For` if it looks like an IP address, else `request.getRemoteAddr()`). Stores them as request attributes `CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE` and `CorrelationIdFilter.SOURCE_IP_ATTRIBUTE`, and echoes the id in the response header `X-Correlation-Id`. |
| `AuditService` | Constructor `AuditService(AuditLogRepository repository, Clock clock, tools.jackson.databind.json.JsonMapper jsonMapper)`. `void record(AuditActor actor, String action, String resourceType, String resourceId, AuditOutcome outcome, Map<String, Object> before, Map<String, Object> after)`: saves one entry with `occurredAt = clock.instant()`, the actor's id and role, the correlation id and source address from the current request's attributes (null when there is no current request, e.g. a scheduled job), and `before`/`after` written as JSON (null stays null). Throws `IllegalArgumentException` if a key of `before` or `after` contains `password`, `hash`, `token` or `secret` (any letter case). `AuditPageResponse listPage(int page, int size)` returns entries newest first. |
| `AuditController` | `GET /api/v1/admin/audit?page=&size=` (defaults 0 and 50; `page` ≥ 0, `size` 1 to 50, validated by the record `dto.AuditPageParams`), 200 `dto.AuditPageResponse(List<AuditEntryResponse> content, int page, int size, long totalElements, int totalPages)`. `dto.AuditEntryResponse` has every column as a field (`id, occurredAt, actorUserId, actorRole, action, resourceType, resourceId, outcome, sourceIp, correlationId, beforeJson, afterJson`). |
| Security | `/api/v1/admin/**` is `hasRole("ADMIN")` in all three services (Auth gains this rule and maps the token's `role` claim to `ROLE_<role>`). No token → 401; USER → 403; ADMIN → 200. |
| Migration | `V2__audit_log.sql` in each service creates `audit_log` (columns of SPEC-R2 3.2: id, occurred_at, actor_user_id, actor_role, action, resource_type, resource_id, outcome, source_ip, correlation_id, before_json TEXT, after_json TEXT). `schema.sql` regenerated. |
| Frontend | `com.gameflix.web.CorrelationHeadersInterceptor implements ClientHttpRequestInterceptor`: on each outgoing call it sets `X-Correlation-Id` (one random UUID per incoming browser request, stored as the request attribute `CorrelationHeadersInterceptor.CORRELATION_ID_ATTRIBUTE` so every call of one page uses the same id) and `X-Forwarded-For` (the browser's `request.getRemoteAddr()`), read through `RequestContextHolder`. With no current request it sends a new UUID and no `X-Forwarded-For`. `AuthClient`, `CatalogClient` and `SubscriptionClient` register it on their `RestClient`. |

## Acceptance criteria

| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Per service, a Mockito test proves `record(...)` saves one entry with every field: time from the fixed clock, actor id and role, action, resource type and id, outcome, the correlation id and source address from the current request, and `before`/`after` as JSON (`{"title":"Old"}` → `{"title":"New"}` example). | Behavior 3; Done when 2 |
| AC-2 | Per service, a test proves `record(...)` with a `before` key `passwordHash` (or `token`) throws `IllegalArgumentException` and saves nothing. | Behavior 6 |
| AC-3 | Per service, a test proves `AuditLogRepository` is not a `CrudRepository`, declares no method whose name starts with `delete`, `update` or `remove`, and every `@Column` of `AuditLogEntry` has `updatable = false`. | Failure cases; Done when 3 |
| AC-4 | Per service, a web-slice test proves `GET /api/v1/admin/audit` is 401 without a token, 403 with a USER token and 200 with an ADMIN token. | Behavior 4; Failure cases; Done when 4 |
| AC-5 | Per service, a test proves `CorrelationIdFilter` keeps a valid incoming id, replaces an invalid one with a UUID, creates one when absent, takes the first `X-Forwarded-For` entry, and echoes the id in the response. | Behavior 1 |
| AC-6 | A frontend test proves an outgoing call carries `X-Correlation-Id` and `X-Forwarded-For` (the browser's address), and that two calls during one browser request share the id. | Behavior 1; Done when 5 |
| AC-7 | Each service has `V2__audit_log.sql`; on the running stack each schema's history has version 2 and `audit_log` exists. | Behavior 2 |
| AC-8 | `scripts/flow-check.sh` gains checks that each service (8080, 8082, 8083; base URLs from `AUTH_BASE_URL`, `CATALOG_BASE_URL`, `SUBSCRIPTION_BASE_URL`) echoes a sent `X-Correlation-Id` and creates one when none is sent, and still passes as a whole. No existing check is removed. | Done when 6 |
| AC-9 | No new dependency; no feature calls `record` yet; `scripts/verify.sh` passes. | Constraints; Out of scope; Done when 1 |
