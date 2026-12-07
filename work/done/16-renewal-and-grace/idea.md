# Renewal, grace period and recovery

## Goal
Renew subscriptions at period end, give seven days of grace when payment fails, then end
access, and let the subscriber recover (REQ-SUB-020 to 023, 026 to 028, 031). SPEC-R2
section 7.4.

## Who it is for
Subscribers; the demo (through a time-travel script).

## Behavior
Payment is simulated (D-68). Each subscription's simulated payment method is `OK` or
`FAILING`: `PUT /api/v1/subscriptions/current/simulated-payment-method` `{"status":"FAILING"}`
→ 200.

`LifecycleJob` calls `SubscriptionService.processDue(now)` every
`gameflix.jobs.interval-seconds`:
1. CANCELED and `period_end` passed → EXPIRED.
2. ACTIVE and `period_end` passed: method OK → `RENEWAL` invoice PAID (Premium monthly: 14.99)
   and `period_end` moves forward one month. Method FAILING → `RENEWAL` invoice FAILED, status
   GRACE, `grace_started_at` = now.
3. GRACE for 7 days or more → PAST_DUE.

Examples: GRACE on day 3 → play is granted and every signed-in page shows the banner "Your
last payment failed. Your access ends on Dec 14, 2026." with an "Update payment" link. On day
8 → PAST_DUE and play is denied with NO_SUBSCRIPTION.

`POST /api/v1/subscriptions/current/payment-recovery` `{"outcome":"PAID"}` from GRACE or
PAST_DUE → `RENEWAL` invoice PAID, status ACTIVE, method OK, `period_end` one interval after
its old value (or after now, if that would still be in the past). `DECLINED` → `RENEWAL`
invoice FAILED, nothing else changes. Any other status → 409
`{"message":"This subscription has no payment to recover"}`.

Pages: the banner; `GET /account/payment` with simulated Pay and Decline; a switch on the
account page labelled "Simulation only: make my next payment fail".

`scripts/demo-time-travel.sh <username> renew-due | grace-over` changes dates in this
project's Compose MySQL only (`period_end` to one minute ago; `grace_started_at` to 8 days
ago) and prints what it changed.

## Out of scope
Payment-failure emails. Applying a pending plan change at renewal (run 17 adds it to step 2).
Stripe.

## Constraints
The job class only calls the service method with `clock.instant()`; all rules are in
`processDue(now)`. One failing subscription must not stop the others. The demo script states
at its top and in the README that it is a demo tool, not a product feature. ADR-007 records
scheduled jobs and simulated renewals (reverses D-08 and D-45).

## Depends on
04-key-ids-and-service-token, 15-subscription-states.

## Done when
1. `scripts/verify.sh` passes.
2. `SubscriptionServiceTest` has one test per transition: CANCELED→EXPIRED, ACTIVE renewed,
   ACTIVE→GRACE, GRACE stays at 6 days, GRACE→PAST_DUE at 7 days, recovery PAID from GRACE and
   from PAST_DUE, recovery DECLINED, recovery refused when ACTIVE.
3. A test proves one subscription throwing does not stop the next from being processed.
4. A frontend test proves the banner appears on a signed-in page only while status is GRACE.
5. `flow-check.sh` gains: set FAILING, `demo-time-travel.sh renew-due`, wait for the job, see
   the banner and still play; `grace-over`, wait, play is denied; recover with PAID, play
   works.
6. The script refuses to run when the Compose MySQL container is not this project's.
