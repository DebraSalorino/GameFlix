# Plan: 03-audit-and-correlation

| Step | What | Files (per service: auth, catalog, subscription) |
|---|---|---|
| 1 | Migration `V2__audit_log.sql`; entity `AuditLogEntry`; `AuditOutcome`, `AuditActor`; `AuditLogRepository` (plain `Repository`). | `db/migration/V2__audit_log.sql`, 4 classes |
| 2 | `CorrelationIdFilter` (first filter; request attributes; response header). | 1 class |
| 3 | `AuditService` (record, listPage, sensitive-key guard) and `AuditController` with `dto.AuditPageParams`, `dto.AuditEntryResponse`, `dto.AuditPageResponse`. | 2 classes, 3 records |
| 4 | Security: Auth gets `/api/v1/admin/**` → ADMIN and a role converter (same as Catalog's). Catalog/Subscription already have the rule. | `auth-service/.../SecurityConfig.java` |
| 5 | Frontend: `CorrelationHeadersInterceptor`, registered by the three clients. | `web-frontend`: 1 new class, 3 clients |
| 6 | `scripts/flow-check.sh`: correlation checks per service. Regenerate `schema.sql` ×3. | `scripts/flow-check.sh`, `*/schema.sql` |
| 7 | Quick verify after each step; full verify; review; records (walkthrough, VERIFICATION, TECH_DEBT: X-Forwarded-For trust, D-73 code-level append-only). | records |
