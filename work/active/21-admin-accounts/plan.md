# Plan: 21-admin-accounts

| Step | What | Files |
|---|---|---|
| 1 | Auth: `RequestRefusedException`, `User.unlock`/`changeRegion`, search query, DTOs, `AdminAccountService` (audited, transactional), `AdminAccountController`. | auth |
| 2 | Subscription: override list query, DTOs, `AdminSubscriptionService` (reuses the user-facing rules), `AdminSubscriptionController` with the 405 PUT. | subscription |
| 3 | Web: DTOs, client methods, `AdminAccountPageController` behind `AdminInterceptor`, two templates, index link. | web |
| 4 | Flow check (override for a user without a plan), records. | scripts, records |
