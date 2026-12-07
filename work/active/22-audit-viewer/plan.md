# Plan: 22-audit-viewer

| Step | What | Files |
|---|---|---|
| 1 | DTOs `AuditEntry`, `AuditPage`, `AuditRow`; `adminAudit` in the three clients. | web dto, clients |
| 2 | `AuditLogMerger` (merge, order, slice, same-request marks). | web |
| 3 | `AdminAuditPageController` behind `AdminInterceptor`; `admin/audit.html`; index link. | web |
| 4 | Flow check, records. | scripts, records |
