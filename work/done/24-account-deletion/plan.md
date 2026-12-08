# Plan: 24-account-deletion

| Step | What | Files |
|---|---|---|
| 1 | Catalog and Subscription: `DELETE /api/v1/internal/users/{id}/data` (SERVICE only), `UserDataService` (audited). | catalog, subscription |
| 2 | Auth: V10 columns, `AccountStatus`, `User` methods, sign-in/refresh refusal, client calls, `AccountDeletionService` (request, recover, anonymizeDue), job, controller, public recovery path, 503 handler, admin status. | auth |
| 3 | Web: deletion and recovery pages, links on account and login pages. | web |
| 4 | `demo-time-travel.sh deletion-due`, ADR-008, flow check, records. | scripts, docs |
