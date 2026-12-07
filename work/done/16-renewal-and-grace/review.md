# Review: 16-renewal-and-grace

Independent review of `git diff main...HEAD` (branch `run/16-renewal-and-grace`, 4f8f1d7) against
spec.md (contract, AC-1..AC-6), idea.md, assumptions.md, SPEC-R2 3.6/7.4/8.2, D-95, D-96, ADR-007,
E-3/E-4, architecture.md and conventions.md.

What I ran: `acceptance.sh` (16 PASS, 0 FAIL, 0 SKIP); `./mvnw -B -q verify` in subscription-service
and web-frontend (both exit 0); 10 requests against 8081/8083 with my own throwaway user
`rev16_*` (subscription 12); `scripts/demo-time-travel.sh` on that user only (renew-due and
grace-over: both worked, the job moved it ACTIVE → GRACE → PAST_DUE within seconds, and the UTC
timestamps matched); read-only SQL. Nothing else was changed.

## Findings

### 1. blocker: a double-click on "Pay" charges two or more renewals for one period
`subscription-service/src/main/java/com/gameflix/subscription/SubscriptionService.java:342-371`
(`recoverPayment`), with `web-frontend/src/main/resources/templates/payment.html:12-15`.

`recoverPayment` has no `@Transactional` and no row lock. It reads the current subscription,
checks GRACE/PAST_DUE, saves an invoice, then saves the subscription. Concurrent requests all pass
the status check before any of them saves. **Reproduced live:** with subscription 12 in PAST_DUE, three
concurrent `POST /api/v1/subscriptions/current/payment-recovery {"outcome":"PAID"}` all answered
200 and wrote three `RENEWAL PAID 14.99` invoices (ids 10, 11, 12), with one period end
(2027-01-07). The web Pay form has no JavaScript guard, so a double-click or a browser retry does the
same thing. Run 15's review fixed exactly this class of bug for checkout (`confirmPayment` uses
`findByIdWithLock` + `@Transactional`, D-94, "one payment writes one invoice"). Run 16 brings the
bug back on the new payment path, and the billing history in the demo would show the duplicate
charges. Fix: the same pattern, `@Transactional` plus a `PESSIMISTIC_WRITE` reload of the current
subscription, then re-check the status after the lock.

### 2. should-fix: the job and user actions overwrite each other's changes (no lock, no `@Version`)
`SubscriptionService.java:264-300` (`processDue`/`processOne`), `:236` (`cancel`), `:370`
(`recoverPayment`), `:393` (`setSimulatedPaymentMethod`); `Subscription.java` (no `@Version`).

`processDue` is not transactional, and `spring.jpa.open-in-view=false`, so the entities from
`findByStatusAnd...` are detached. `processOne` then calls `save` (which merges), and that copies
**every** column of the stale copy back to the row. User actions work the same way. These lost
updates follow:
- Step 2 loads subscription X as ACTIVE. The user cancels X (row now CANCELED). The job then renews
  its stale copy and saves it: the cancel is lost (status ACTIVE again, `canceled_at` back to null),
  and the user is charged a RENEWAL they had canceled.
- Step 3 loads X as GRACE. The user pays (row ACTIVE, method OK, a PAID invoice). The job then saves
  the stale copy as PAST_DUE with the old `period_end`/`grace_started_at`: the user has paid and
  has no access.
- Step 2 loads X with method OK. The user ticks "make my next payment fail". The job's save puts
  OK back.

The window is milliseconds per subscription, but it grows with the size of each list, because every
row in a step is loaded before the first one is processed. The project has no `@Version` and no
lock on these paths. D-96 and TD-22 only cover the invoice/status two-save gap, not this. Fix: in
`processOne`, inside a transaction, reload the row with the existing lock and re-check its status
and dates before acting (this also closes TD-22). Or add `@Version` to `Subscription`, which turns
a lost update into an `OptimisticLockException` that `processOne` already logs and retries on the
next run.

### 3. should-fix: AC-6's refusal check never exercises the label check it claims to prove
`work/active/16-renewal-and-grace/acceptance.sh:146-165`.

`COMPOSE_PROJECT_NAME=gameflix-not-this-project` makes `docker compose ps -q mysql` return nothing.
The script therefore refuses at the "not running" branch (`demo-time-travel.sh:43-46`), and the
`working_dir` label comparison (`:47-51`), the actual "container is not this project's"
safeguard, is never run by any check. The "nothing changed" assertion is also hollow: it greps for
`->|→`, which the script never prints, even on success (it prints "Before:/After:"). AC-6 is
recorded as met, but no check covers that branch. The code itself looks right: I could not find a way to
make a foreign container pass the label check, short of a container started from this same folder.

### 4. nit: repeated catch-up renewals after downtime; a paying subscriber is denied meanwhile
`SubscriptionService.java:324`. Each job run moves `period_end` forward by one interval from the
old end. After the job has been down for N months, it takes N runs to catch up (N invoices, which is
arguably correct billing). Until then `period_end` is still in the past, so `grantsAccess` denies an
ACTIVE, paying user. It recovers within N × interval seconds, so this is harmless in the demo, but
it is not documented in KNOWN_LIMITATIONS or ADR-007.

### 5. nit: the banner can show a date already past
`web-frontend/src/main/java/com/gameflix/web/ServiceErrorHandler.java:104-111`. The banner shows
while the status is GRACE. Between `grace_started_at + 7 days` and the job's next run, access is
already denied (E-3), but the banner still says "Your access ends on <yesterday>". It could also
check `hasAccess` (already in the response). The date is UTC by contract, so a US evening user sees the
next day's date. That matches the spec, but the spec does not say "UTC" next to the date.

### 6. nit: the payment-method switch shows for CANCELED (and PAST_DUE) subscriptions
`web-frontend/src/main/resources/templates/account.html` (form `th:if="${subscription != null}"`),
`SubscriptionService.java:383`. On a CANCELED plan the setting has no effect (no renewal will
happen). This matches the spec's "no current → 404" contract, but it shows the user a meaningless
control. Showing it only for ACTIVE (and perhaps GRACE) would be clearer.

### 7. nit: `SimulatedPaymentMethodRequest` has no Bean Validation
`subscription-service/src/main/java/com/gameflix/subscription/dto/SimulatedPaymentMethodRequest.java`.
conventions.md says "Validate all input with Bean Validation on request records". The record
relies on a hand check in the service instead. This is acceptable because the spec fixes the
message "Choose OK or FAILING", but a `@Pattern(regexp = "OK|FAILING", message = ...)` would follow the
convention, provided the handler passes the message through.

### 8. nit: import formatting in ServiceErrorHandler
`ServiceErrorHandler.java:18-23`: there is a double blank line before the new `java.time` imports
and no blank line between the imports and the class Javadoc.

## Checked and found fine
- Ordering within one `processDue`: each step's list is fetched once before that step runs, so a
  subscription renewed in step 2 is not renewed twice in one run. A GRACE created in step 2 has
  `grace_started_at = now` and cannot match step 3's `≤ now − 7 days`. Step 1 and step 2 have disjoint
  statuses.
- Error isolation: there is one try/catch per subscription, the log line holds only the step, id
  and exception class, and `LifecycleJob.run` catches as well. `fixedDelay` on Spring's
  single-thread scheduler means runs never overlap.
- Scheduling is on in Compose (`gameflix.jobs.enabled` defaults to true). The interval goes from
  `.env`/Compose to the properties. make-env.sh only appends a missing non-secret key.
- Recovery rules (GRACE/PAST_DUE only, old end + 1 interval or now + 1 interval, method OK, grace
  cleared, DECLINED writes only a FAILED invoice) and the amounts in `BigDecimal` via `priceFor`.
- Web: SameSite=Strict is the project's CSRF stance (TokenCookie). A 409 on `/account/payment`
  redirects to `/account`. An unknown `outcome` reaches the service, gets a 400 and is handled by
  `ServiceErrorHandler`, so it is never reported as "declined". The banner uses `role="status"`
  inside the header. It runs only on signed-in GETs, swallows `RestClientException`, and is not
  applied to `@ExceptionHandler` pages. The extra call per page is recorded as TD-23.
- demo-time-travel.sh: the username regex is the registration rule (`RegisterRequest`); spec.md's
  `^[A-Za-z0-9_]{3,30}$` is the stale one. Quotes cannot reach SQL. The statement is passed as
  `$0` to `sh -c` inside the container, so there is no shell injection. The password stays inside the
  container. Nothing from `.env` is printed. With no matching subscription it exits 1 after a
  no-op UPDATE. `set -euo pipefail` aborts with mysql's own message when a query fails.
- flow-check: each wait polls up to about 60 s and is followed by an `expect_text`, so a timeout
  fails rather than passing. `end_all_sessions` keeps the session limit from causing false failures.
  The one session left open does not exceed the limit in `check_cancel`.
- Tests: no fixture was weakened (ServiceErrorHandlerTest only gains the new constructor argument).
  The new tests carry Rule/Sends/Expects. The ADR, walkthrough, README, VERIFICATION, TD-22/23,
  KNOWN_LIMITATIONS and CHANGELOG are consistent with the code.

## Resolution (by the builder, after the review)
1. Fixed (blocker): `subscription.version` (V4, `@Version`) and `@Transactional` on
   `recoverPayment`: concurrent "Pay" requests read the same version; the second commit is
   refused and its invoice rolled back; it answers 409 "This subscription changed at the same
   moment. Please try again." (`GlobalExceptionHandler`; test `recovery_concurrentChange_returns409`).
2. Fixed: the same `@Version` covers the job against cancel, recovery and the payment-method
   switch (all three transactional now). The job saves the subscription before writing the
   renewal invoice, so a refused save writes no invoice (test
   `processDue_changedMeanwhile_noInvoiceForIt`); the refused one is retried next run. ADR-007,
   TD-22, D-96 updated.
3. Fixed: the refusal check now requires "Refusing" and no "Before:"; a new check
   `check_refuses_other_working_dir` runs the script through a symbolic link so the label
   comparison itself refuses ("belongs to").
4. Recorded in KNOWN_LIMITATIONS and ADR-007.
5. Fixed: the banner also needs `hasAccess`; "UTC" recorded in KNOWN_LIMITATIONS.
6. Fixed: the switch shows only for an ACTIVE plan.
7. Kept: the contract and its slice test pin the service's message "Choose OK or FAILING"
   (assumption 9).
8. Fixed: import spacing.
