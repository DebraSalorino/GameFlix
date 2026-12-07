# Spec: 15-subscription-states

SPEC-R2 7.1 to 7.3, 8.2 (account Plan section and billing history); REQ-SUB-009, 029, 030, 032;
rules E-3, E-4. Every criterion traces to `idea.md`.

## Contract: subscription-service (`com.gameflix.subscription`)

| Type | Shape |
|---|---|
| Migration `V3__subscription_states.sql` | `subscription` gains `canceled_at` DATETIME(6) NULL, `grace_started_at` DATETIME(6) NULL, `payment_method_status` VARCHAR(20) NOT NULL DEFAULT 'OK'. Table `invoice`: `id` BIGINT AUTO_INCREMENT PK, `subscription_id` BIGINT NOT NULL (FK `subscription.id`), `user_id` BIGINT NOT NULL (index), `kind` VARCHAR(20) NOT NULL, `amount` DECIMAL(10,2) NOT NULL, `currency_code` VARCHAR(3) NOT NULL, `outcome` VARCHAR(20) NOT NULL, `created_at` DATETIME(6) NOT NULL. |
| `SubscriptionStatus` | `PENDING, ACTIVE, GRACE, PAST_DUE, CANCELED, EXPIRED` (stored as text). |
| `Subscription` | new getters `getCanceledAt()`, `getGraceStartedAt()`, `getPaymentMethodStatus()` (String, "OK" by default); `void cancel(Instant when)` (status CANCELED, `canceledAt` = when; `periodEnd` unchanged); `void startGrace(Instant when)` (status GRACE, `graceStartedAt` = when) — used by tests now and by run 16. |
| `Invoice` (`@Entity`, table `invoice`) | nested `public enum Kind { INITIAL, RENEWAL, UPGRADE }` and `public enum Outcome { PAID, FAILED }` (stored as text); constructor `Invoice(Subscription subscription, Long userId, Kind kind, BigDecimal amount, String currencyCode, Outcome outcome, Instant createdAt)`; getters `getId`, `getSubscription`, `getUserId`, `getKind`, `getAmount`, `getCurrencyCode`, `getOutcome`, `getCreatedAt`. |
| `InvoiceRepository extends JpaRepository<Invoice, Long>` | `List<Invoice> findByUserIdOrderByCreatedAtDescIdDesc(Long userId)`. |
| `SubscriptionRepository` | adds `Optional<Subscription> findFirstByUserIdAndStatusInOrderByIdDesc(Long userId, Collection<SubscriptionStatus> statuses)`. |
| `EntitlementService` | `public boolean grantsAccess(Subscription subscription, Instant now)` (E-3): false for null; ACTIVE or CANCELED → `periodEnd` not null and after `now`; GRACE → `graceStartedAt` not null and `now` before `graceStartedAt + 7 days`; any other status → false. `startSession` condition 1 uses the user's current subscription (as below) and this method; denial NO_SUBSCRIPTION as today. |
| `SubscriptionService` | "current" = newest (highest id) subscription with status ACTIVE, GRACE or PAST_DUE, or CANCELED with `periodEnd` after now. `getCurrentSubscription` → 404 "No active subscription" when none. `checkout` → 409 "You already have a subscription" while a current one exists. `confirmPayment` PAID also saves one `INITIAL` invoice: amount = plan monthly or annual price for the interval, currency = the subscription's, outcome PAID. `CurrentSubscriptionResponse cancel(CurrentUser user)`: current must be ACTIVE, else 409 "Only an active subscription can be canceled"; sets CANCELED via `cancel(now)`; returns the current response. `List<InvoiceResponse> listInvoices(CurrentUser user)`: newest first. Constructor gains `InvoiceRepository invoiceRepository` and `EntitlementService entitlementService` (check `SubscriptionServiceTest` for the order you choose and keep it consistent; put them last, in that order). |
| dto | `CurrentSubscriptionResponse` adds, after `concurrentSessions`: `boolean hasAccess`, `Instant canceledAt`, `Instant graceEndsAt` (graceStartedAt + 7 days, or null), `String paymentMethodStatus`, `PendingChangeResponse pendingChange` (always null in this run). `record PendingChangeResponse(String planName, Instant effectiveAt)`. `record InvoiceResponse(Long invoiceId, String kind, BigDecimal amount, String currency, String outcome, Instant createdAt)`. |
| `SubscriptionController` | `POST /api/v1/subscriptions/current/cancel` → 200 current response; `GET /api/v1/subscriptions/invoices` → 200 list. USER/ADMIN token. |

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| dto | `CurrentSubscription` adds `boolean hasAccess, Instant canceledAt, Instant graceEndsAt, String paymentMethodStatus` (extra JSON ignored); `record Invoice(Long invoiceId, String kind, BigDecimal amount, String currency, String outcome, Instant createdAt)`. |
| `SubscriptionClient` | `CurrentSubscription cancel(String token)`; `List<Invoice> listInvoices(String token)`. |
| `AccountPageController` | `GET /account` also puts `invoices`; `GET /account/cancel` → view `cancel-confirm` with `subscription` (no current → `redirect:/account`); `POST /account/cancel` → `redirect:/account?canceled`; a 409 → `redirect:/account?cancelError`. No token → `redirect:/login`. |
| Templates | `account.html` Plan section: status, "Access until {date}" (or period end), Cancel link (only when ACTIVE) to `/account/cancel`, notices for `canceled` and `cancelError`; "Billing history" table (date, kind, amount with currency, outcome; caption; empty state "No invoices yet."). `cancel-confirm.html`: "Cancel your {plan} plan?", "You keep access until {MMM d, yyyy}." (UTC), a POST "Cancel my plan" button and a "Keep my plan" link. Landmarks, no JavaScript. |
| Checkout 409 text | The plans page shows the service's new message "You already have a subscription". |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | `grantsAccess`: one test per status; CANCELED one second before and after `periodEnd`; GRACE at 6 and 8 days. | Behavior 2; Done 2 |
| AC-2 | PAID writes one INITIAL invoice (Premium monthly EU → 14.99 EUR, PAID); invoices endpoint newest first. | Behavior 3; Done 3 |
| AC-3 | `current` includes the new fields; returns a CANCELED subscription before its end and 404 after. | Behavior 4; Done 4 |
| AC-4 | Cancel: ACTIVE → CANCELED with `canceledAt`, `periodEnd` kept, `hasAccess` true; play still granted before `periodEnd`, NO_SUBSCRIPTION after; cancel on PENDING/none → 409 message; checkout while current → 409 "You already have a subscription". | Behavior 5–6; Done 3 |
| AC-5 | Account page: status, cancel confirmation "You keep access until …", billing history. | Behavior 8 |
| AC-6 | `flow-check.sh`: cancel, see "You keep access until", still play; `scripts/verify.sh` passes. | Done 1, 5 |
