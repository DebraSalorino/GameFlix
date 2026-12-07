# Review: 17-plan-changes

Reviewer: independent (no knowledge of how this was built). Scope: `git diff main...HEAD` on
`run/17-plan-changes` (commits 4942e58..a995f8c) against `spec.md` (contract, AC-1..AC-6),
`idea.md`, `assumptions.md`, SPEC-R2 7.1/7.3/7.4/7.5/8.2, D-94/D-96/D-97, E-3/E-4,
`docs/architecture.md`, `docs/conventions.md`.

What I ran: `work/active/17-plan-changes/acceptance.sh` (11 passed, 0 failed, 0 skipped);
`./mvnw -B -q verify` in `subscription-service` and `web-frontend` (no failing or erroring
surefire report). I did not make live requests beyond the acceptance script's: the flow check
`check_upgrade` already exercises the web upgrade path end to end, and nothing below needed a
live repro.

Checked and found correct: the `prorate` worked example (5.00 x 1,296,000 / 2,678,400 = 2.4193
-> 2.42), half-up rounding, the clamp at 0 after the period end, annual periods; `periodStart =
end - one interval` stays correct after recovery (for "now + interval" the start is the recovery
moment; for "old end + interval" it is the old end, which is the period that was paid);
`upgrade` PAID under `@Transactional` + `@Version` (a parallel second PAID either fails
`requireHigher` with 400 or fails the version check at commit, and the invoice is rolled back with
it, so no double charge); `schedulePendingChange` replace semantics (assigned id -> `merge`,
SELECT then UPDATE); FK on `subscription_id` (only PENDING subscriptions are ever deleted, and they
cannot hold a pending change); `cancel()` removing the pending change; the extra `findById` in
`toCurrentResponse` (one PK lookup, `newPlan` eager); `Object` return of `upgrade` (Jackson
serializes the runtime type; the controller test asserts both bodies, and the flow check proves the
web side reads the PAID body); SameSite=Strict on the token cookie covers the new POST forms; the
four new endpoints act only on the caller's own subscription (no id from the client); test fixture
changes only append `null` for the new `pendingChange` component (nothing weakened); the flow check
cannot false-PASS (an empty `ultimate_path` makes the next `expect_text` fail, and the earlier
TIER_TOO_LOW check on Starfall proves tier 3 was refused before the upgrade).

## Findings

### 1. should-fix: a scheduled downgrade can be lost (and the user charged the old price) at renewal
`subscription-service/src/main/java/com/gameflix/subscription/SubscriptionService.java:333-352`
(`renewOrStartGrace`).

`processDue` is not `@Transactional` (and `spring.jpa.open-in-view=false`), so each repository
call commits on its own. The pending row is deleted at line 336 **before** the subscription is
saved at line 352. If that save then fails on `@Version` (a user changed the subscription between
the job's read and its save, for example the simulated payment-method switch, which the demo uses
around renewals), `processOne` logs and moves on: the in-memory `changePlan` is discarded, but the
pending row is already gone. The next job run finds the subscription still ACTIVE on the old plan
with no pending change and renews it at the old, higher price. The user's "Switch at renewal" has
silently disappeared. This contradicts the run 16 review rule this same method documents ("the
subscription is saved first ... then the charge is recorded"): the irreversible side effect is
done before the guarded write.

Fix (simplest): delete the pending row **after** `subscriptionRepository.save(subscription)`
succeeds. If the save fails, the row survives and the next run applies it; if the delete itself
fails after the save, the leftover row only re-applies the same plan next period (and an upgrade
or cancel removes it). A `TransactionTemplate` around the step would be the complete fix. Add a
unit test where `subscriptionRepository.save` throws `ObjectOptimisticLockingFailureException`
and assert `pendingPlanChangeRepository.delete` was not called.

(Related, minor: the reverse race also exists. If the user presses "Keep my current plan" after
the job has read the pending row but before line 336, the job still applies the downgrade the
user just withdrew, because `cancelPendingChange` does not touch the subscription's version.)

### 2. should-fix: a successful upgrade gives no confirmation
`web-frontend/src/main/java/com/gameflix/web/SubscriptionPageController.java:122` redirects to
`/account?upgraded`, but no template reads `param.upgraded` (`grep -rn upgraded
web-frontend/src/main/resources/templates` finds nothing). Every other plan-change outcome has a
`role="status"` notice (`plans.html` `upgradeDeclined`, `switchScheduled`, `switchCanceled`), but
after paying, the one that matters most is silent. The user lands on the account page with no
message that the charge went through. Screen-reader users get no status message at all (WCAG
4.1.3). Add a `role="status"` line on `account.html` for `param.upgraded` (for example "Your plan
is now Ultimate."), and a web test for it.

### 3. nit: the quoted amount and the charged amount are computed separately
`SubscriptionService.upgradeQuote` (GET) and `upgrade` (POST) each call `prorate` with their own
`clock.instant()`. The page says "You pay 2.42 EUR now", and the invoice can be 2.41 if the user
waits (with a 5.00 monthly difference the cent changes about every 1.5 h, and faster for annual
plans). Simulated money, but the page promises an exact amount. Either say "about" or accept a
small difference and document it in KNOWN_LIMITATIONS.

### 4. nit: a DECLINED upgrade is not idempotent
`SubscriptionService.java:468-471`: the DECLINED branch writes a FAILED invoice without touching
the subscription, so `@Version` never sees it. A double-click on Decline writes two FAILED UPGRADE
invoices to the billing history. Recovery's DECLINED path (run 16) has the same behavior, so this
is consistent and harmless (no money). Worth one line in KNOWN_LIMITATIONS.

### 5. nit: double-clicking Pay shows an error after a successful upgrade
The browser follows the second POST's response. That request gets 400 ("Choose a higher plan",
because the plan is already Ultimate) or 409 (version clash), so the user sees "That plan change
is not possible right now." (`plans.html` `changeError`) even though they were charged and
upgraded. Low impact. Could be handled by redirecting a 400 on upgrade to `/account` when the
current plan already equals the target.

### 6. nit: two concurrent "Switch at renewal" requests can answer 500
`SubscriptionService.java:501`: `save` with an assigned id is SELECT-then-INSERT. Two first-time
requests in parallel both see no row and both INSERT, so the second gets a duplicate-key
`DataIntegrityViolationException`, which `GlobalExceptionHandler` turns into a generic 500.
Unlikely in a demo.

### 7. nit: the plans page offers actions that always fail for non-ACTIVE subscriptions
`web-frontend/src/main/resources/templates/plans.html` (the `th:if="${current != null}"` block):
for CANCELED, GRACE or PAST_DUE users the page shows "Upgrade to ..." and "Switch at renewal",
and each one ends in the generic "That plan change is not possible right now." This is accepted
in assumptions.md 6, but the notice does not say why. Showing the actions only when
`current.status == 'ACTIVE'`, or making the notice say "Only an active subscription can change
plan", would be clearer at no cost.

### 8. nit: the proration edge cases the spec leaves open
`SubscriptionService.java:538-549`.
- The month-end clamp: a subscription bought on Jan 31 ends Feb 28 (`plusMonths` clamps), and
  `minusMonths` from Feb 28 gives Jan 28. The "period" is then 31 days long when the user paid
  for 28, which undercharges slightly. This follows the spec's literal rule ("starts one interval
  before `period_end`").
- Nothing guards against a negative result if a higher tier were ever cheaper, or against a
  result above the full difference if `period_end` is more than one interval ahead (only possible
  through manual SQL edits).
- An ACTIVE subscription past its `period_end` that the job has not processed yet can be
  upgraded for 0.00, which writes a PAID UPGRADE invoice for 0.00.

All of these are defensible. The 0.00 case is documented in assumptions.md 5. None needs code
now.

### 9. nit: records
- `docs/walkthroughs/plan-changes.md:17` says "The plans page and account page show 'Switching to
  Essential on …'". The account page (`account.html:32-35`) shows "Switching to Essential" with no
  date. Fix either the page (SPEC-R2 8.2 asks only for "pending change") or the sentence.
- `account.html:35`: the link text "change" relies on its surrounding text for meaning. That
  passes WCAG 2.4.4 (in context), but "Change plan" would be clearer to screen readers listing
  links.
- `docs/evidence/run-16-renewal-and-grace.txt` is edited on this branch (commit 4942e58,
  "run 16: evidence test count"). It replaces a broken summary line with counts. That is fine if
  the counts were taken at run 16's final commit. The commit does not say so; confirm, or label
  the line with when the counts were taken.

## No blockers
None of the findings blocks merging. Finding 1 is the only one that can lose a user's choice and
change what they pay, so it should be fixed (with its test) before the run is marked done.
Finding 2 is a small, user-visible gap in the spec's own flow.

## Resolution (by the builder, after the review)
1. Fixed: `renewOrStartGrace` applies the pending plan in memory, saves the subscription, and only
   then deletes the pending row (and writes the invoice). Test
   `processDue_pendingChange_keptWhenTheSaveIsRefused`. The reverse race ("Keep my current plan"
   during the job run) is recorded as accepted: the job reads the row a moment earlier.
2. Fixed: the account page shows "Upgrade complete. Your new plan applies now." (`role="status"`).
3, 4, 5, 8. Recorded in KNOWN_LIMITATIONS (the run 16 recovery decline included).
6. Kept: two first-time "Switch at renewal" requests in the same instant can give one a 500;
   the second request just needs repeating (rare double submit).
7. Fixed: the error notice says why ("Plan changes need an active plan, and an upgrade must be to a
   higher plan.").
9. Fixed: walkthrough wording; the account link reads "Change plan". The run 16 evidence edit
   (commit 4942e58) replaced an empty "Tests:" line with the counts from that run's quick verify.
