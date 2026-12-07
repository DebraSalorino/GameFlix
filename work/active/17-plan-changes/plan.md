# Plan: 17-plan-changes

| Step | What | Files |
|---|---|---|
| 1 | V5 `pending_plan_change`; `PendingPlanChange` and repository; `Subscription.changePlan`; `SubscriptionService` quote, upgrade, schedule/cancel downgrade, `prorate`, renewal applies the pending change, cancel and upgrade remove it, current response fills `pendingChange`; four endpoints. | subscription |
| 2 | Web: DTOs, client calls, plans page labels and actions, upgrade page, account page line. | web |
| 3 | Flow check, records. | scripts, records |
