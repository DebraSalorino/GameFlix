# Plan: 15-subscription-states

| Step | What | Files |
|---|---|---|
| 1 | V3 migration; six statuses; `Subscription` cancel/grace fields; `Invoice` and repository. | subscription |
| 2 | `EntitlementService.grantsAccess` (ACTIVE/CANCELED/GRACE) and current statuses; `SubscriptionService` current rule, INITIAL invoice, cancel, invoices; controller endpoints; response fields. | subscription |
| 3 | Web: DTOs, `SubscriptionClient.cancel/listInvoices`, cancel confirmation, Plan status and Billing history on the account page. | web |
| 4 | Flow check, records. | scripts, records |
