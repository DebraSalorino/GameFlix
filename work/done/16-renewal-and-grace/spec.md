# Spec: 16-renewal-and-grace

SPEC-R2 3.6, 7.4, 8.2 (grace banner, `/account/payment`); REQ-SUB-020 to 023, 026 to 028, 031;
D-68; reverses D-08 and D-45 (ADR-007). Every criterion traces to `idea.md`.

## Contract: subscription-service (`com.gameflix.subscription`)

| Type | Shape |
|---|---|
| `Subscription` | adds `void renew(Instant newPeriodEnd)` (status stays ACTIVE, `periodEnd` = new), `void markPastDue()` (status PAST_DUE), `void expire()` (status EXPIRED), `void recover(Instant newPeriodEnd)` (status ACTIVE, `periodEnd` = new, `graceStartedAt` = null, payment method "OK"), `void setPaymentMethodStatus(String status)`. |
| `SubscriptionRepository` | adds `List<Subscription> findByStatusAndPeriodEndBefore(SubscriptionStatus status, Instant moment)` and `List<Subscription> findByStatusAndGraceStartedAtLessThanEqual(SubscriptionStatus status, Instant moment)`. |
| `SubscriptionService` | `void processDue(Instant now)`: (1) every CANCELED with `periodEnd` before now → `expire()`; (2) every ACTIVE with `periodEnd` before now → payment method "OK": save a RENEWAL invoice PAID at the plan's price for the interval and `renew(periodEnd + one interval)`; "FAILING": RENEWAL invoice FAILED and `startGrace(now)`; (3) every GRACE with `graceStartedAt` ≤ now − 7 days → `markPastDue()`. Each subscription is handled in its own try/catch: one that throws is logged (class name and subscription id only) and the others still run. `CurrentSubscriptionResponse setSimulatedPaymentMethod(CurrentUser user, String status)`: status must be "OK" or "FAILING" (else 400 "Choose OK or FAILING"); no current → 404 "No active subscription"; saves and returns the current response. `CurrentSubscriptionResponse recoverPayment(CurrentUser user, PaymentOutcome outcome)`: current must be GRACE or PAST_DUE, else 409 "This subscription has no payment to recover"; PAID → RENEWAL invoice PAID and `recover(newEnd)` where `newEnd` = old `periodEnd` + one interval, or now + one interval if that is not after now; DECLINED → RENEWAL invoice FAILED, nothing else changes. Returns the current response. One interval = one calendar month (MONTHLY) or year (ANNUAL) in UTC. |
| `LifecycleJob` (`@Component`) | Constructor `LifecycleJob(SubscriptionService subscriptionService, Clock clock)`; `@Scheduled(fixedDelayString = "${gameflix.jobs.interval-seconds}", timeUnit = SECONDS)` method `void run()` calls `subscriptionService.processDue(clock.instant())` inside a try/catch that logs and returns. Runs only when scheduling is enabled (`SchedulingConfig`). |
| dto | `record SimulatedPaymentMethodRequest(String status)`; `record PaymentRecoveryRequest(PaymentOutcome outcome)` (missing or unknown outcome → 400 via the existing validation/handler). |
| `SubscriptionController` | `PUT /api/v1/subscriptions/current/simulated-payment-method` → 200 current; `POST /api/v1/subscriptions/current/payment-recovery` → 200 current. USER/ADMIN token. |
| Properties / env | `gameflix.jobs.interval-seconds=${GAMEFLIX_JOBS_INTERVAL_SECONDS:60}` (commented); Compose passes `GAMEFLIX_JOBS_INTERVAL_SECONDS` to subscription-service (default 60); `.env.example` 60; `scripts/make-env.sh` writes 5 for local use (so the flow check need not wait a minute). |

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| `SubscriptionClient` | `CurrentSubscription setSimulatedPaymentMethod(String token, String status)`; `CurrentSubscription recoverPayment(String token, String outcome)`. |
| `ServiceErrorHandler` | constructor gains `SubscriptionClient subscriptionClient` (third). `@ModelAttribute("graceEndsOn")`: for a signed-in GET, the current subscription's `graceEndsAt` formatted "MMM d, yyyy" (English, UTC) when its status is GRACE; otherwise null; any `RestClientException` → null. |
| `fragments.html` | When `graceEndsOn` is set: a banner (`role="status"`) right under the header: "Your last payment failed. Your access ends on {graceEndsOn}." with a link "Update payment" to `/account/payment`. |
| `AccountPageController` | `GET /account/payment` → view `payment` with `subscription` when the current status is GRACE or PAST_DUE, else `redirect:/account`; `POST /account/payment` (`outcome` PAID or DECLINED) → `recoverPayment` → `redirect:/account?recovered` (PAID) or `redirect:/account?paymentDeclined` (DECLINED); a 409 → `redirect:/account`. `POST /account/payment-method` (`failing`: "true" or missing) → `setSimulatedPaymentMethod(token, "FAILING" or "OK")` → `redirect:/account?paymentMethodSaved`. No token → `redirect:/login`. Exact signatures: `String paymentPage(HttpServletRequest request, Model model)`, `String recoverPayment(String outcome, HttpServletRequest request)`, `String setPaymentMethod(boolean failing, HttpServletRequest request)`. |
| Templates | `payment.html`: "Update payment", status and what is owed (plan, price is not needed), simulated Pay and Decline buttons (one POST form each), "Simulation only" note; landmarks, no JavaScript. `account.html`: a form with a labelled checkbox "Simulation only: make my next payment fail" (checked when `paymentMethodStatus` is FAILING) and a Save button; notices for `recovered`, `paymentDeclined`, `paymentMethodSaved`; for GRACE or PAST_DUE an "Update payment" link. |

## Demo script

`scripts/demo-time-travel.sh <username> renew-due | grace-over`: a demo tool, not a product feature
(stated at its top and in README.md). Refuses unless `docker compose ps -q mysql` (run from this
folder) gives a running container whose label `com.docker.compose.project.working_dir` is this
folder. Username must match `^[A-Za-z0-9_]{3,30}$`. `renew-due`: sets `period_end` to one minute ago
on that user's ACTIVE or CANCELED subscriptions; `grace-over`: sets `grace_started_at` to 8 days
ago on that user's GRACE subscriptions. Prints the subscription ids and old → new values it
changed (never `.env`, never passwords). Exit 1 with a message when nothing matched or on refusal.

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | One test per transition: CANCELED→EXPIRED; ACTIVE renewed (invoice PAID 14.99, period end +1 month); ACTIVE→GRACE (invoice FAILED); GRACE stays at 6 days; GRACE→PAST_DUE at 7 days; recovery PAID from GRACE and from PAST_DUE (including the "after now" case); recovery DECLINED; recovery refused when ACTIVE. | Behavior; Done 2 |
| AC-2 | One subscription throwing does not stop the next. | Constraints; Done 3 |
| AC-3 | Simulated payment method: OK/FAILING saved; other values 400. | Behavior |
| AC-4 | The banner appears on a signed-in page only while GRACE. | Behavior; Done 4 |
| AC-5 | `/account/payment` with Pay and Decline; the account page switch. | Behavior |
| AC-6 | The script refuses for a container that is not this project's; `flow-check.sh`: FAILING, renew-due, banner and still play; grace-over, play denied; recover PAID, play works; `scripts/verify.sh` passes; ADR-007. | Done 1, 5, 6 |
