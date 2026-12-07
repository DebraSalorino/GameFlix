# Subscription states, invoices and cancellation

## Goal
Add the lifecycle statuses, an invoice record, the richer "current subscription" answer, and
cancellation at period end (REQ-SUB-009, 029, 030, 032). SPEC-R2 sections 7.1 to 7.3.

## Who it is for
Subscribers managing their plan; later runs (renewal, plan changes, administration).

## Behavior
- Statuses are text: PENDING, ACTIVE, GRACE, PAST_DUE, CANCELED, EXPIRED.
- `grantsAccess(subscription, now)` (E-3) is true for ACTIVE or CANCELED before `period_end`,
  and for GRACE before `grace_started_at` + 7 days. Otherwise false.
- The simulated checkout's PAID confirmation also writes an `INITIAL` invoice: Premium monthly
  in the EU → amount 14.99, currency EUR, outcome PAID.
- `GET /api/v1/subscriptions/current` returns the newest subscription that is ACTIVE, GRACE,
  PAST_DUE, or CANCELED with `period_end` ahead, with the existing fields plus `hasAccess`,
  `canceledAt`, `graceEndsAt`, `paymentMethodStatus` (`OK`), `pendingChange` (null). None →
  404 `{"message":"No active subscription"}`.
- `POST /api/v1/subscriptions/current/cancel`: ACTIVE with `period_end` 2026-12-31 → status
  CANCELED, `canceledAt` now, `hasAccess` true; a play request on Dec 20 is still granted; on
  Jan 1 it is denied with NO_SUBSCRIPTION. No refund, no invoice.
- Failure cases: cancel when not ACTIVE → 409
  `{"message":"Only an active subscription can be canceled"}`; checkout while such a
  subscription exists → 409 `{"message":"You already have a subscription"}`.
- `GET /api/v1/subscriptions/invoices` → the user's invoices, newest first.
- Account page: Plan section shows status and period end, a Cancel button with a confirmation
  step ("You keep access until Dec 31, 2026."), and a Billing history table.

## Out of scope
The job that moves CANCELED to EXPIRED and renews (run 16). Plan changes (run 17).

## Constraints
Migration adds `canceled_at`, `grace_started_at`, `payment_method_status` to `subscription`
and creates `invoice`. Money stays `BigDecimal`. The 409 checkout message changes from "You
already have an active subscription"; update its test and the frontend text together.

## Depends on
02-flyway.

## Done when
1. `scripts/verify.sh` passes.
2. `EntitlementServiceTest` has one `grantsAccess` test per status, including CANCELED the
   second before and the second after `period_end`, and GRACE at 6 and 8 days.
3. `SubscriptionServiceTest`: cancel sets CANCELED and keeps `period_end`; cancel on PENDING
   is refused; PAID writes one INITIAL invoice with the right amount and currency.
4. A test proves `current` returns a CANCELED subscription before its end and 404 after.
5. `flow-check.sh` gains: cancel, see "You keep access until", and still play a game.
