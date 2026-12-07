# Plan changes

## Goal
Upgrade immediately for a prorated charge, and schedule downgrades for the end of the period
(REQ-SUB-034 to 039). SPEC-R2 section 7.5.

## Who it is for
Subscribers changing plan.

## Behavior
Subscriber on Premium monthly (14.99), `period_end` 2026-12-31T00:00Z, now 2026-12-16T00:00Z.
The period started one month earlier, 2026-11-30, so it is 31 days long with 15 left.
- `GET /api/v1/subscriptions/current/upgrade-quote?planId=<Ultimate>` → `proratedAmount`
  = (19.99 − 14.99) × 15 ÷ 31 = **2.42**, currency of the subscription.
- `POST .../current/upgrade` `{"planId":<Ultimate>,"outcome":"PAID"}` → `UPGRADE` invoice PAID
  for 2.42; the plan is Ultimate now; `period_end` unchanged; a tier-3 game plays at once.
- `"outcome":"DECLINED"` → `UPGRADE` invoice FAILED; plan unchanged; 200
  `{"status":"DECLINED","message":"Your upgrade was not completed. Your plan has not changed."}`.
- `PUT .../current/pending-change` `{"planId":<Essential>}` → 200
  `{"planName":"Essential","effectiveAt":"2026-12-31T00:00:00Z"}`. A second request replaces
  the first. `DELETE .../current/pending-change` → 204 (404 when none).
- At renewal (`processDue` step 2) a pending change is applied first, then the renewal is
  charged at the new plan's price (Essential monthly: 9.99) and the pending row is removed.
- Failure cases: quote or upgrade to an equal or lower plan → 400
  `{"message":"Choose a higher plan to upgrade"}`; downgrade to an equal or higher plan → 400
  `{"message":"Choose a lower plan to schedule a downgrade"}`; any of these when the
  subscription is not ACTIVE → 409.
- An upgrade or a cancellation removes any pending change.
- Plans page with a subscription: "Current plan" on the user's plan; "Upgrade" on higher plans
  leading to a page that shows the prorated amount with simulated Pay and Decline; "Switch at
  renewal" on lower plans; a pending change with "Keep my current plan".

## Out of scope
Changing the billing interval. Refunds.

## Constraints
Table `pending_plan_change` with `subscription_id` as both primary key and foreign key, so a
subscription can hold at most one. Proration uses seconds, `BigDecimal`, rounded half-up to 2
decimals, with prices for the subscription's own interval.

## Depends on
16-renewal-and-grace.

## Done when
1. `scripts/verify.sh` passes.
2. A test reproduces the worked example and gets exactly 2.42.
3. Tests: upgrade PAID, upgrade DECLINED, downgrade scheduled, downgrade replaced, pending
   change cancelled, pending change applied at renewal and charged 9.99.
4. Tests for each 400 and the 409.
5. A frontend test proves the plans page labels the three plans correctly for a Premium
   subscriber.
6. `flow-check.sh` gains: upgrade Premium to Ultimate with Pay, then play a tier-3 game.
