# Walkthrough: renewal, grace and recovery (run 16)

SPEC-R2 3.6, 7.4, 8.2; REQ-SUB-020 to 023, 026 to 028, 031; D-95, D-96; ADR-007.

## The job
| Step | File · method | What happens |
|---|---|---|
| 1 | `LifecycleJob.run` | Every `gameflix.jobs.interval-seconds` (60; 5 locally): `SubscriptionService.processDue(clock.instant())`; any failure is logged and the job runs again next time. |
| 2 | `processDue` step 1 | `findByStatusAndPeriodEndBefore(CANCELED, now)` → `expire()` → EXPIRED. |
| 3 | `processDue` step 2 → `renewOrStartGrace` | `findByStatusAndPeriodEndBefore(ACTIVE, now)`: payment method OK → RENEWAL invoice PAID (`priceFor`) and `renew(old end + 1 interval)`; FAILING → RENEWAL invoice FAILED and `startGrace(now)`. |
| 4 | `processDue` step 3 | `findByStatusAndGraceStartedAtLessThanEqual(GRACE, now − 7 days)` → `markPastDue()`. |
| 5 | `processOne` | Each subscription in its own try/catch, so one failure does not stop the rest. |

`EntitlementService.grantsAccess` (E-3) already gives GRACE 7 days of access and PAST_DUE none, so
play is granted during grace and denied with NO_SUBSCRIPTION afterwards.

## What the user sees
- `ServiceErrorHandler.graceEndsOn` → `fragments.html`: "Your last payment failed. Your access
  ends on Dec 14, 2026." with "Update payment" on every signed-in page while GRACE.
- `/account/payment` (`AccountPageController.paymentPage`) for GRACE or PAST_DUE: Pay / Decline →
  `recoverPayment` → `SubscriptionService.recoverPayment`: PAID → RENEWAL invoice PAID, `recover`
  (ACTIVE, method OK, grace cleared, end = old end + 1 interval or now + 1 interval); DECLINED →
  FAILED invoice only.
- The account page's checkbox "Simulation only: make my next payment fail" →
  `setPaymentMethod` → `SubscriptionService.setSimulatedPaymentMethod`.

## Demo
`scripts/demo-time-travel.sh <username> renew-due` then wait a few seconds: GRACE and the banner;
`grace-over`: PAST_DUE; Pay on `/account/payment`: ACTIVE again. Tests: `SubscriptionServiceTest`,
`LifecycleJobTest`, `SubscriptionRenewalControllerTest`, `GraceBannerWebTest`,
`AccountPaymentPagesTest`, `AccountPaymentWebTest`; flow check `check_renewal_and_grace`.
