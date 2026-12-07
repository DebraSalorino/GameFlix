# Walkthrough: plans, checkout, payment and play in the browser (M-04, M-05, M-06)

SPEC: docs/SPEC.md section 8. The Subscription endpoints are traced in
`subscribe-and-checkout.md` and `play-access-decision.md`.

| Page | File · method | What happens |
|---|---|---|
| `GET /plans` | `SubscriptionPageController.plans` → `SubscriptionClient.listPlans(token)` | Three plans with monthly and annual prices in the account's currency (USD when signed out). Each card has a GET form: plan id + Monthly/Annual + "Choose". |
| `GET /checkout?planId=2&interval=MONTHLY` | `checkoutForm` → `showCheckout` | Needs sign-in (else `redirect:/login`). Shows the plan, interval and price, and an **unticked** checkbox with the exact acknowledgement text (`WITHDRAWAL_TEXT`). |
| `POST /checkout` | `checkout` → `SubscriptionClient.checkout` | An unticked box sends nothing, so `withdrawalAcknowledged` defaults to false. 400 → the service's message under the checkbox; 409 → the service's "You already have a subscription" at the top (run 15); 201 → `redirect:/checkout/{id}/pay` (built from the id). |
| `GET /checkout/{id}/pay` | `payForm` | "Simulated payment. No card is charged." with Pay and Decline buttons (`name="outcome"`, values PAID / DECLINED). |
| `POST /checkout/{id}/pay` | `pay` → `SubscriptionClient.confirmPayment` | Only PAID or DECLINED are passed on. PAID → `redirect:/account?paid`; DECLINED → `redirect:/plans?declined`; 403/409 → message on the pay page. |
| `POST /play/{gameId}` | `play` → `SubscriptionClient.startSession` | 201 → "Now playing {title}" and an End session button (model name `playSession`). 403 → `getResponseBodyAs(ApiError.class)` gives the reason code and message; `addHelpLink` picks plans (NO_SUBSCRIPTION, TIER_TOO_LOW), account (SESSION_LIMIT) or the catalog. 503 (Catalog down behind Subscription) → error page. |
| `GET /account` | `AccountPageController.account` | `AuthClient.me` (username, email, region, role — read from `/api/users/me`, not the token), `currentSubscription` (plan and period end, or "No plan yet"), `listSessions` (table with an End button each). |
| `POST /account/sessions/{id}/end` | `endSession` → `SubscriptionClient.endSession` | DELETE `/api/v1/sessions/{id}` → `redirect:/account?ended`. |

Evidence: `docs/evidence/phase-4.txt` (all of these driven with curl).
