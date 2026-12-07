# Walkthrough: plans, checkout and the simulated payment (M-04)

Requests traced through `subscription-service`. SPEC: docs/SPEC.md section 7. Decision D-02
(simulated checkout instead of Stripe).

## Token → `CurrentUser` (every protected request)
1. `SecurityConfig.securityFilterChain`: the resource server reads `Authorization: Bearer <jwt>`.
2. `SecurityConfig.jwtDecoder`: checks the HS256 signature with the shared `JWT_SECRET`, `exp`
   and `iss` = `gameflix-auth`. Failure → 401 before any controller.
3. `SecurityConfig.currentUserConverter` → `CurrentUser.from(jwt)`: reads `sub`, `role`,
   `region` — the only place claims are read (rule E-1). The role becomes `ROLE_USER`/`ROLE_ADMIN`.
4. Controllers receive it with `@AuthenticationPrincipal CurrentUser user`.

## `GET /api/v1/plans`
Public. `SubscriptionController.listPlans` → `SubscriptionService.listPlans(user)`: with no token
`user` is null and the currency is USD; otherwise `currencyFor(user.region())` looks up
`region_currency` (US→USD, EU→EUR, UK→GBP). Same numbers in every currency.

## `POST /api/v1/subscriptions/checkout` `{"planId":2,"interval":"MONTHLY","withdrawalAcknowledged":true}`

| Step | File · method | What happens |
|---|---|---|
| 1 | `dto/CheckoutRequest` + `@Valid` | `planId` and `interval` required; an unknown interval such as `WEEKLY` cannot be read → `HttpMessageNotReadableException` → 400 "Invalid input". |
| 2 | `SubscriptionService.checkout` | Acknowledgement false or missing → `ApiException(400, "You must accept the withdrawal acknowledgement")`. |
| 3 | same | Unknown plan → 404 "Plan not found". |
| 4 | same, `findCurrent` | A current subscription (ACTIVE, GRACE, PAST_DUE, or CANCELED before its `period_end`; run 15) → 409 "You already have a subscription". |
| 5 | same | Deletes the user's older PENDING subscriptions; saves a new PENDING one with the region's currency, `withdrawal_acknowledged_at` = now, `policy_version` "2026-12". |
| 6 | `SubscriptionController.checkout` | 201 `{"subscriptionId","status":"PENDING","checkoutUrl":"/checkout/{id}/pay"}`. |

## `POST /api/v1/subscriptions/{id}/payment-confirmation` `{"outcome":"PAID"}`

| Step | File · method | What happens |
|---|---|---|
| 1 | `SubscriptionController.confirmPayment` | Thin caller (rule E-5): first `requireOwner`, then `confirmPayment`. |
| 2 | `SubscriptionService.requireOwner` | Missing → 404; another user's → 403. |
| 3 | `SubscriptionService.confirmPayment(subscriptionId, outcome)` | Not PENDING → 409. DECLINED → row deleted, 200 `{"status":"DECLINED"}`. PAID → `Subscription.activate(now + 1 month or 1 year)`, saved, 200 `{"subscriptionId","status":"ACTIVE"}`. A future Stripe webhook would call this same method. |

## `GET /api/v1/subscriptions/current`
`SubscriptionService.getCurrentSubscription` → the ACTIVE subscription whose `period_end` is
ahead, or 404 "No active subscription". The frontend uses it on the game page and account page.

Errors: every `ApiException` becomes `{"message":"..."}` with its status in
`GlobalExceptionHandler.handleApiException`.

Evidence: `docs/evidence/phase-3.txt`. Tests: `SubscriptionServiceTest` (4).
