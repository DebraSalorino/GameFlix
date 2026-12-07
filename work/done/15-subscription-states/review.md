# Review: 15-subscription-states

Reviewer: independent code review (Claude Code subagent), 2026-12-07. Scope: `git diff main...HEAD`
on `run/15-subscription-states` against spec.md (contract, AC-1..AC-6), idea.md, assumptions.md,
SPEC-R2 7.1–7.3 and 8.2, D-94, E-3/E-4, architecture.md, conventions.md.

What I ran: `acceptance.sh` (18 PASS, 0 FAIL); subscription-service and web-frontend tests (all
pass; EntitlementServiceTest 8 → 21, SubscriptionServiceTest 4 → 16); read-only SQL (V3 applied,
`invoice` FK and index present, existing rows got `payment_method_status = 'OK'`); about 12 live
requests with a throwaway account `rev_1796676504` (Premium annual, subscription 9, now CANCELED;
it also holds the two duplicate invoices from finding 1).

Checked and found correct: V3 migration and schema.sql match the live table; `grantsAccess`
boundaries (period end exclusive, GRACE `isBefore(start + 7 days)`, null fields and null status
give false); "current" = highest id among ACTIVE/GRACE/PAST_DUE/CANCELED with the CANCELED date
check (CANCELED past end followed by a new checkout works; a PENDING row is never current); older
PENDING clean-up cannot hit the invoice FK (PENDING rows never have invoices); the removed
repository method has no remaining caller; invoices endpoint is scoped to the token's user id;
cancel POST relies on SameSite=Strict like every other form (D-49, SPEC-R2 8.4); amounts render
as "149.99 EUR" (DECIMAL(10,2) keeps scale 2); table has caption and `scope="col"` headers; the
only intended existing-test change is the 409 text; flow-check `check_cancel` uses a fresh
account and cannot pass on a denial page.

## Findings

### 1. should-fix — Double "Pay" writes two INITIAL invoices; activation and invoice are not atomic
`subscription-service/src/main/java/com/gameflix/subscription/SubscriptionService.java:184-194`

`confirmPayment` reads the row, checks `status == PENDING`, saves ACTIVE, then saves the invoice,
with no lock, no `@Version` and no `@Transactional`. Two concurrent PAID requests both pass the
PENDING check. Reproduced live: two parallel `POST /checkout/9/pay outcome=PAID` → both 302
`/account?paid`, and `invoice` rows 2 and 3 are both `INITIAL 149.99 EUR PAID` for subscription 9;
the account page's Billing history shows the charge twice. Before this run the race was harmless
(activating twice); now it creates a false money record and breaks AC-2's "one INITIAL invoice".
Separately, because the two saves are separate transactions, if the invoice insert fails the
subscription stays ACTIVE with no invoice and the user sees an error page although they are
subscribed. Fix the simplest way the project already uses (D-89): `@Transactional` on
`confirmPayment` with the subscription row read `FOR UPDATE` (a `@Lock(PESSIMISTIC_WRITE)` finder),
or a conditional `UPDATE ... WHERE id = ? AND status = 'PENDING'` whose row count decides. The
same missing lock lets two concurrent cancels both return 200 (`canceled_at` = last writer;
reproduced) — harmless, but the same fix applied to `cancel` (line 224) closes it.

### 2. should-fix — The frontend ignores `hasAccess`, but "current" no longer means "can play"
`web-frontend/src/main/java/com/gameflix/web/CatalogPageController.java:177-183`;
`web-frontend/src/main/resources/templates/account.html:22-29`

Before this run `GET /current` only returned a subscription that gave access, and the game page
relies on that: any current subscription with a high enough tier shows "Included in your plan"
and a Play button. Now `current` also returns PAST_DUE, GRACE after 7 days, and (per D-94) ACTIVE
past `period_end` — all with `hasAccess: false`. Those users see "Included in your plan", press
Play and get NO_SUBSCRIPTION. With no renewal job until run 16, every monthly subscription reaches
this state one month after checkout. The account page likewise shows status ACTIVE, a "Period
ends" date in the past and a working "Cancel plan" link. `hasAccess` was added to the web DTO
(`dto/CurrentSubscription.java:30`) but is read nowhere. Use it: game page "included" only when
`hasAccess`; account page shows that access has ended. Add a test for the game page with
`hasAccess=false`.

### 3. should-fix — No test pins which statuses count as "current"; "cancel on PENDING" is not really tested
`subscription-service/src/test/java/com/gameflix/subscription/SubscriptionServiceTest.java:386,430`;
`EntitlementServiceTest.java:92,447`

Every test stubs `findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection())`, so the
status list passed (`EntitlementService.CURRENT_STATUSES`, `EntitlementService.java:37`) is never
checked. Adding PENDING or EXPIRED to that list would keep every test green, yet it would make an
unpaid checkout block checkout and be "current". `cancel_withNoCurrent_is409` claims to cover
"cancel on PENDING is refused" (idea.md Done 3) but only mocks an empty result. There is also no
test that checkout succeeds after a CANCELED subscription has ended (SPEC-R2 7.2 "checkout works
again"), only the 409 before. Add: a test asserting `CURRENT_STATUSES` (or capturing the argument)
equals ACTIVE, GRACE, PAST_DUE, CANCELED; and a checkout test with a CANCELED-past-end current.

### 4. should-fix — The confirmation page is offered for a plan that cannot be canceled
`web-frontend/src/main/java/com/gameflix/web/AccountPageController.java:208-213`

`GET /account/cancel` redirects only when there is no current subscription. For a CANCELED (or
GRACE/PAST_DUE) plan it still shows "Cancel your Premium plan?" with the button; pressing it gives
409 → `?cancelError`. Reproduced live after canceling. The contract only required the "no current"
redirect, but the page is a dead end; redirect to `/account` unless `status` is ACTIVE (the same
condition the account page uses for the link).

### 5. should-fix — Older walkthroughs and Javadoc still describe the old rule and message
`docs/walkthroughs/subscribe-and-checkout.md:26`, `docs/walkthroughs/subscribe-and-play-pages.md:10`,
`subscription-service/src/main/java/com/gameflix/subscription/ApiException.java:7`

They still say `findCurrent` means "an ACTIVE subscription with `period_end` ahead" and quote
409 "You already have an active subscription". Debra explains the code from these walkthroughs on
camera; they now contradict the code and D-94. (docs/SPEC.md and evidence files are historical and
can stay.)

### 6. nit — Dates on the confirmation page follow the browser's language
`web-frontend/src/main/resources/templates/cancel-confirm.html:11`

`#temporals.format(..., 'MMM d, yyyy', 'UTC')` uses the request locale: with
`Accept-Language: de-DE` the page says "You keep access until Dez. 7, 2027." in an English
sentence. Same pre-existing pattern in `history.html:24`; the game page formats in Java with a
fixed formatter. Harmless for the demo, but the spec's "Dec 31, 2026" is not guaranteed.

### 7. nit — Subscriptions paid before V3 have no invoice
`subscription-service/src/main/resources/db/migration/V3__subscription_states.sql`

The live database has 7 ACTIVE subscriptions paid before this run and no invoice for any of them,
so their Billing history says "No invoices yet." Either backfill an INITIAL invoice in V3 or add
one line to `docs/KNOWN_LIMITATIONS.md` (`scripts/demo-reset.sh` makes it moot for the demo).

### 8. nit — Missing exact-boundary and null tests for `grantsAccess`
`subscription-service/src/test/java/com/gameflix/subscription/EntitlementServiceTest.java:245-377`

CANCELED exactly at `periodEnd` is tested, but GRACE exactly at start + 7 days, ACTIVE/CANCELED
with a null `periodEnd`, and GRACE with a null `graceStartedAt` are not. The code handles all of
them correctly (false); a test each would lock that in, since run 16 will touch this method.

No blockers. Findings 1–5 should be fixed before the run is marked done; 1 is the only one that
corrupts stored data.

## Resolution (by the builder, after the review)
1. Fixed: `confirmPayment` is `@Transactional` and first locks the row
   (`SubscriptionRepository.findWithLockById`, `PESSIMISTIC_WRITE`); a second "Pay" waits, then
   sees ACTIVE and gets 409, and activation and invoice commit together. The cancel race is
   harmless and recorded in KNOWN_LIMITATIONS. The two duplicate invoices the reviewer created
   live are on the reviewer's throwaway account.
2. Fixed: the game page shows "Your plan does not give access right now" (`VIEWER_NO_ACCESS`)
   when `hasAccess` is false (test `currentWithoutAccess_showsNoAccess`); the account page says
   so too and hides "Cancel plan".
3. Fixed: `current_asksForExactlyTheFourCurrentStatuses`, `checkoutAfterCanceledPlanEnded_works`.
4. Fixed: `/account/cancel` redirects unless the plan is ACTIVE (test
   `cancelConfirm_forCanceledPlan_redirectsToAccount`).
5. Fixed: the two walkthroughs and the `ApiException` Javadoc.
6. Fixed for the cancel page (formatted in Java, English, UTC); History page recorded in KNOWN_LIMITATIONS.
7. Recorded in KNOWN_LIMITATIONS.
8. Fixed: `grantsAccess_graceExactlySevenDays_isFalse`, `grantsAccess_missingDates_isFalse`.
