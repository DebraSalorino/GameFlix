# Walkthrough: subscription states, invoices and cancellation (run 15)

SPEC-R2 7.1 to 7.3, 8.2; REQ-SUB-009, 029, 030, 032; rules E-3, E-4; D-94.

## Paying for a checkout
`SubscriptionService.confirmPayment(PAID)`: the PENDING subscription becomes ACTIVE for a month or
a year, then an `Invoice` (kind INITIAL, the plan's monthly or annual price, the subscription's
currency, outcome PAID) is saved.

## The current subscription (`GET /api/v1/subscriptions/current`)
| Step | File · method | What happens |
|---|---|---|
| 1 | `SubscriptionService.findCurrent` | `SubscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(user, CURRENT_STATUSES)`: the newest ACTIVE, GRACE, PAST_DUE or CANCELED subscription; a CANCELED one only until `period_end`. None → 404 "No active subscription". |
| 2 | `SubscriptionService.toCurrentResponse` | The old fields plus `hasAccess` (from `EntitlementService.grantsAccess`), `canceledAt`, `graceEndsAt` (grace start + 7 days), `paymentMethodStatus`, `pendingChange` (null until run 17). |

## The access rule (E-3)
`EntitlementService.grantsAccess(subscription, now)`: ACTIVE or CANCELED → `period_end` after now;
GRACE → now before grace start + 7 days; anything else → false. `startSession` uses it for
condition 1, so a canceled plan still plays until its period ends and then gets NO_SUBSCRIPTION.

## Canceling
| Step | File · method | What happens |
|---|---|---|
| 1 | web `AccountPageController.cancelConfirm` | `GET /account/cancel`: "Cancel your Premium plan?" and "You keep access until Dec 31, 2026." |
| 2 | web `AccountPageController.cancel` | `POST /account/cancel` → `SubscriptionClient.cancel` → `/account?canceled` (a 409 → `?cancelError`). |
| 3 | `SubscriptionController.cancel` → `SubscriptionService.cancel` | The current subscription must be ACTIVE (else 409 "Only an active subscription can be canceled"); `Subscription.cancel(now)` sets CANCELED and `canceled_at`; `period_end` stays; no refund, no invoice. |

The account page shows the status, "Access until …" for a canceled plan, and the billing history
(`GET /api/v1/subscriptions/invoices`, newest first). Tests: `EntitlementServiceTest`,
`SubscriptionServiceTest`, `SubscriptionStatesControllerTest`, `AccountCancelPagesTest`,
`AccountCancelWebTest`; flow check `check_cancel`.
