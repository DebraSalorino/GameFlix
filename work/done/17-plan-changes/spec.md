# Spec: 17-plan-changes

SPEC-R2 7.1 (`pending_plan_change`), 7.2 (`pendingChange`), 7.3 (cancel removes it), 7.4 step 2,
7.5, 8.2 (plans page row); REQ-SUB-034 to 039. Every criterion traces to `idea.md`.

## Contract: subscription-service (`com.gameflix.subscription`)

| Type | Shape |
|---|---|
| Migration `V5__pending_plan_change.sql` | Table `pending_plan_change`: `subscription_id` BIGINT NOT NULL PRIMARY KEY (FK `subscription.id`), `new_plan_id` BIGINT NOT NULL (FK `plan.id`), `effective_at` DATETIME(6) NOT NULL, `created_at` DATETIME(6) NOT NULL. |
| `PendingPlanChange` (`@Entity`) | `@Id Long subscriptionId` (assigned, column `subscription_id`); `@ManyToOne Plan newPlan` (`new_plan_id`); constructor `PendingPlanChange(Long subscriptionId, Plan newPlan, Instant effectiveAt, Instant createdAt)`; getters `getSubscriptionId`, `getNewPlan`, `getEffectiveAt`, `getCreatedAt`. |
| `PendingPlanChangeRepository extends JpaRepository<PendingPlanChange, Long>` | (inherited `findById`, `save`, `deleteById`, `existsById`). |
| `Subscription` | adds `void changePlan(Plan newPlan)`. |
| dto | `record UpgradeQuoteResponse(Long planId, String planName, BigDecimal proratedAmount, String currency)`; `record UpgradeRequest(@NotNull Long planId, @NotNull PaymentOutcome outcome)`; `record UpgradeDeclinedResponse(String status, String message)`; `record PendingChangeRequest(@NotNull Long planId)`; `PendingChangeResponse(String planName, Instant effectiveAt)` (exists). |
| `SubscriptionService` | Constructor gains `PendingPlanChangeRepository pendingPlanChangeRepository` as the last parameter. `UpgradeQuoteResponse upgradeQuote(CurrentUser user, Long planId)`; `Object upgrade(CurrentUser user, Long planId, PaymentOutcome outcome)` → PAID: UPGRADE invoice PAID for the prorated amount, `changePlan(newPlan)`, pending change removed, returns the `CurrentSubscriptionResponse`; DECLINED: UPGRADE invoice FAILED for the prorated amount, nothing else changes, returns `UpgradeDeclinedResponse("DECLINED", "Your upgrade was not completed. Your plan has not changed.")`. `PendingChangeResponse schedulePendingChange(CurrentUser user, Long planId)` (replaces any existing; `effectiveAt` = the subscription's `periodEnd`). `void cancelPendingChange(CurrentUser user)` (404 "No pending plan change" when none). `static BigDecimal prorate(BigDecimal oldPrice, BigDecimal newPrice, Instant now, Instant periodEnd, BillingInterval interval)` (package-private): (new − old) × seconds(now → periodEnd) ÷ seconds(periodEnd − one interval → periodEnd), `RoundingMode.HALF_UP`, scale 2; seconds left never below 0. |
| Rules | Unknown plan → 404 "Plan not found". No current subscription, or not ACTIVE → 409 "Only an active subscription can change plan". Upgrade/quote to a plan whose tier is not higher → 400 "Choose a higher plan to upgrade". Downgrade to a plan whose tier is not lower → 400 "Choose a lower plan to schedule a downgrade". Prices use the subscription's interval. `cancel` and a PAID upgrade delete the pending change. `processDue` step 2: a pending change for the subscription is applied first (`changePlan`, row deleted), then the renewal is charged at the (new) plan's price. `toCurrentResponse` fills `pendingChange` from the repository. |
| `SubscriptionController` | `GET /api/v1/subscriptions/current/upgrade-quote?planId=` → 200; `POST /api/v1/subscriptions/current/upgrade` → 200 (either body); `PUT /api/v1/subscriptions/current/pending-change` → 200; `DELETE /api/v1/subscriptions/current/pending-change` → 204. |

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| dto | `record PendingChange(String planName, Instant effectiveAt)`; `CurrentSubscription` gains `PendingChange pendingChange` last; `record UpgradeQuote(Long planId, String planName, BigDecimal proratedAmount, String currency)`; `record UpgradeResult(String status, String message)`. |
| `SubscriptionClient` | `UpgradeQuote upgradeQuote(String token, Long planId)`; `UpgradeResult upgrade(String token, Long planId, String outcome)`; `PendingChange schedulePendingChange(String token, Long planId)`; `void cancelPendingChange(String token)`. |
| `SubscriptionPageController` | `GET /plans`: when signed in with a current subscription, model `current` (the subscription); otherwise as today. `GET /plans/{planId}/upgrade` → view `upgrade` with `quote` (400/409 → `redirect:/plans?changeError`); `POST /plans/{planId}/upgrade` (`outcome`) → PAID `redirect:/account?upgraded`, DECLINED `redirect:/plans?upgradeDeclined`, 400/409 `redirect:/plans?changeError`; `POST /plans/{planId}/switch-at-renewal` → `redirect:/plans?switchScheduled` (400/409 → `?changeError`); `POST /plans/pending-change/cancel` → `redirect:/plans?switchCanceled`. No token → `redirect:/login`. Exact signatures: `String upgradePage(Long planId, HttpServletRequest request, Model model)`, `String upgrade(Long planId, String outcome, HttpServletRequest request)`, `String switchAtRenewal(Long planId, HttpServletRequest request)`, `String keepCurrentPlan(HttpServletRequest request)`. |
| `plans.html` | With `current`: "Current plan" on the plan whose name equals `current.planName`; on higher tiers a link "Upgrade to {name}" to `/plans/{id}/upgrade`; on lower tiers a POST button "Switch at renewal"; when `current.pendingChange` is set: "Switching to {planName} on {date}" and a POST button "Keep my current plan". No checkout forms then. Without a current subscription: unchanged. Notices for the redirect parameters. |
| `upgrade.html` | "Upgrade to {planName}", "You pay {amount} {currency} now for the rest of this period.", simulated Pay and Decline (POST forms with hidden `outcome`), "Simulation only"; landmarks, no JavaScript. |
| Account page | shows the pending change when set. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | `prorate` on the worked example (14.99 → 19.99, end 2026-12-31T00:00Z, now 2026-12-16T00:00Z, monthly) = exactly 2.42; the quote endpoint returns it with the subscription's currency. | Behavior; Done 2 |
| AC-2 | Upgrade PAID (invoice UPGRADE PAID 2.42, plan Ultimate, period end unchanged, pending removed); DECLINED (invoice FAILED, plan unchanged, the message). | Behavior; Done 3 |
| AC-3 | Downgrade scheduled (Essential, effective at period end), replaced by a second request, cancelled (204; 404 when none); applied at renewal and charged 9.99; cancel removes it. | Behavior; Done 3 |
| AC-4 | Each 400 and the 409. | Failure cases; Done 4 |
| AC-5 | Plans page for a Premium subscriber: Essential "Switch at renewal", Premium "Current plan", Ultimate "Upgrade to Ultimate"; a pending change with "Keep my current plan". | Behavior; Done 5 |
| AC-6 | `flow-check.sh`: upgrade Premium to Ultimate with Pay, then play a tier-3 game; `scripts/verify.sh` passes. | Done 1, 6 |
