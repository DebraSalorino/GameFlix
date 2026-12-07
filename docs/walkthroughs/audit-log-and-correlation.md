# Walkthrough: correlation id, source address and the audit log (run 03)

SPEC-R2 section 3.2; REQ-ADM-024; REQ-CMP-009, 010; D-73, D-81. The same classes exist in
auth-service, catalog-service and subscription-service.

## 1. A browser request reaches a service
| Step | File · method | What happens |
|---|---|---|
| 1 | `web-frontend` page controller → `CatalogClient` (or Auth/Subscription client) | The client's `RestClient` was built with `.requestInterceptor(correlationHeaders)`. |
| 2 | `CorrelationHeadersInterceptor.intercept` | Reads the browser request via `RequestContextHolder`. First call of this page: makes a UUID and stores it as the request attribute `CORRELATION_ID_ATTRIBUTE`; later calls reuse it. Sets `X-Correlation-Id` and `X-Forwarded-For` (the browser's `getRemoteAddr()`). |
| 3 | Service: `CorrelationIdFilter.doFilterInternal` (first filter, before Spring Security) | Keeps the id if it matches `[A-Za-z0-9-]{1,64}`, else makes a UUID. Source address = first `X-Forwarded-For` entry if it looks like an IP, else the connecting address. Stores both as request attributes and echoes `X-Correlation-Id` in the response. |

## 2. A later feature records an audited action
`auditService.record(new AuditActor(1L, "ADMIN"), "GAME_UPDATED", "GAME", "7", AuditOutcome.SUCCESS, Map.of("title","Old"), Map.of("title","New"))`
| Step | File · method | What happens |
|---|---|---|
| 1 | `AuditService.rejectSensitiveKeys` | SECURITY: any key containing password, hash, token or secret → `IllegalArgumentException`, nothing saved. |
| 2 | `AuditService.record` | Reads the correlation id and source address from the current request (null in a scheduled job, whose actor is `AuditActor.system()`), writes before/after with Spring Boot's `JsonMapper`, time from the `Clock`. |
| 3 | `AuditLogRepository.save` → `audit_log` (`V2__audit_log.sql`) | Insert. The repository extends the bare `Repository`, declaring only `save` and the newest-first page query: no update or delete exists; every column is `updatable = false` (append-only in code, D-73). |

Nothing calls `record` yet; runs 05, 07, 09, 20, 21, 23 and 24 will.

## 3. `GET /api/v1/admin/audit?page=0&size=50`
`SecurityConfig` (rule E-7; Auth gained the rule in this run) → no token 401, USER 403 →
`AuditController.listAudit` (`dto.AuditPageParams`: page ≥ 0, size 1–50) →
`AuditService.listPage` → `findAllByOrderByOccurredAtDescIdDesc` → `dto.AuditPageResponse`.

Tests: `AuditServiceTest`, `AuditLogRepositoryTest`, `CorrelationIdFilterTest`,
`AuditControllerSecurityTest` (each service), `CorrelationHeadersInterceptorTest` (frontend);
`scripts/flow-check.sh` `check_correlation`.
