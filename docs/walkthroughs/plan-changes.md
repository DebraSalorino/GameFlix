# Walkthrough: plan changes (run 17)

SPEC-R2 7.5, 8.2; REQ-SUB-034 to 039; D-97.

## Upgrading now (Premium → Ultimate)
| Step | File · method | What happens |
|---|---|---|
| 1 | web `SubscriptionPageController.plans` | With a current subscription: "Current plan" on Premium, "Upgrade to Ultimate" link, "Switch at renewal" on Essential. |
| 2 | web `upgradePage` → `SubscriptionClient.upgradeQuote` | `GET .../current/upgrade-quote?planId=3` → `SubscriptionService.upgradeQuote`: plan exists (404), subscription ACTIVE (409), tier higher (400), then `prorate`. Page: "You pay 2.42 EUR now for the rest of this period." |
| 3 | `SubscriptionService.prorate` | Period start = end minus one interval. (19.99 − 14.99) × seconds left ÷ seconds in the period, half-up to 2 decimals: 5.00 × 15 days ÷ 31 days = 2.42. |
| 4 | web `upgrade` → `SubscriptionService.upgrade` | PAID: UPGRADE invoice PAID 2.42, `Subscription.changePlan(Ultimate)`, period end unchanged, pending downgrade removed (one transaction; `@Version`). DECLINED: UPGRADE invoice FAILED, `{"status":"DECLINED","message":...}`. |
| 5 | `EntitlementService.startSession` | The plan is Ultimate now, so a tier-3 game plays at once. |

## Switching down at renewal (Premium → Essential)
`switchAtRenewal` → `SubscriptionService.schedulePendingChange`: tier must be lower (400), saves
`PendingPlanChange(subscriptionId, Essential, periodEnd)` (a second choice replaces it; the
subscription id is the key). The plans page shows "Switching to Essential on …" (the account page: "Switching to Essential");
"Keep my current plan" → `cancelPendingChange` (404 when none). At the period end,
`processDue` → `renewOrStartGrace` first applies the change, deletes the row, then charges
Essential's price (9.99). Canceling or upgrading removes the pending change.

Tests: `SubscriptionServiceTest` (plan changes), `SubscriptionPlanChangeControllerTest`,
`PlanChangePagesTest`, `PlansPageWebTest`; flow check `check_upgrade`.
