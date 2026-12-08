# Review: run 34-access-explain

Reviewer: independent code review (Claude Code subagent), 2026-12-08. Scope: `git diff main..HEAD`
on `run/34-access-explain`. Live check: `GET /api/v1/access-check?gameId=1` without a token gives
401 on the running stack.

## Verdict

**Approve. No blockers.** I traced `explain` against `startSession` and
`checkConditionsOneToFour` case by case (table below) and found no input where explain says
"allowed" and play would deny, or the reverse, and no input where the reason codes differ. The
detail strings are null-safe on every path. The endpoint is read-only and returns only the
caller's own data, and SERVICE tokens are refused. Two should-fix items remain. The first is
missing agreement tests for the override and non-ACTIVE-status cases: that logic is copied into
`explain`, not shared, so tests are the only guard against drift. The second is a few detail
lines that are true but unhelpful. The rest are nits.

### Agreement trace (explain vs play)

| Case | play (startSession) | explain allowed / reason | Agree |
|---|---|---|---|
| Override, plan covers | override ignored, limit = plan | overrideApplies=false, limit = plan | yes |
| Override, plan too low (ACTIVE) | passes 1-2, limit = plan's | overrideApplies=true, limit = `sessionLimit(plan)` = plan's | yes |
| Override, no current sub | passes 1-2, plan null, limit 1 | overrideApplies=true, limit 1 | yes |
| Override, PAST_DUE / GRACE expired | grantsAccess false, so plan null, limit 1 | same | yes |
| GRACE expired | NO_SUBSCRIPTION | grants=false, plan=null, so NO_SUBSCRIPTION | yes |
| CANCELED after periodEnd | NO_SUBSCRIPTION | same | yes |
| PAST_DUE | NO_SUBSCRIPTION | same | yes |
| ACTIVE, periodEnd null | NO_SUBSCRIPTION | same; detail never formats null | yes |
| GRACE, graceStartedAt null | NO_SUBSCRIPTION | same; the GRACE detail runs only when grants=true, which needs graceStartedAt non-null | yes |
| licence start/end null | LICENSE_EXPIRED | licensed=false; detail "Not in the catalog", no null format | yes |
| region null / permittedRegions null | REGION_BLOCKED | same; "No region on your account" / "Not available in X" | yes |
| session limit with override, no plan | 1 active means SESSION_LIMIT | limit 1, "1 of 1 in use", SESSION_LIMIT | yes |
| no profile on token | **409** "Choose a profile first" | allowed=true possible | differs, as the spec says ("profileId not required") |

Why the null-safety holds: `subscriptionDetail` dereferences `getGraceStartedAt()` and
`getPeriodEnd()` only when `grants` is true. `grantsAccess` returns true only when the relevant
date is non-null. `availabilityDetail` formats `licenseEnd` only when `licensed` is true, which
needs both dates non-null. `planDetail` calls `plan.getName()` only when `planCovers`, which
needs a non-null plan, or after checking `plan != null`.

## Findings

1. **should-fix**: `EntitlementService.java:372-415` (the combination logic is copied) and
   `AccessExplainTest.java:394-530` (the agreement tests). Problem: `explain` reuses the
   per-condition predicates, as rule E-3 requires. It does not reuse the rules that combine
   them. Three rules are re-implemented by hand: an override counts only when the plan does
   not cover; with no plan the limit is 1; the first failure decides the reason code. They
   currently match `checkConditionsOneToFour` (see the trace), but a later change to one copy
   will not reach the other. The `agrees_*` tests cover only the five single-failure ACTIVE
   cases and all-pass. They do not cover override + low tier, override + no plan, override +
   session limit, GRACE expired, CANCELED after period end, PAST_DUE, ACTIVE with null
   periodEnd, null licence dates, or a null region. Fix: add `agrees_*` tests for those cases,
   each comparing `playReason(...)` with `explain(...).reasonCode()`. The `playReason` helper
   makes each one about 8 lines. Optionally, add a Javadoc line to `explain` saying that
   lines 378-390 must stay in step with `checkConditionsOneToFour`.

2. **should-fix**: `EntitlementService.java:441` and `:459`. Problem: when a subscription row
   exists but does not grant access, the checklist says "No active subscription" and "No plan".
   This covers GRACE past 7 days, PAST_DUE, CANCELED after period end, and ACTIVE past
   periodEnd. For a user whose payment failed, "No plan" is misleading, and the page in run 35
   cannot point them to fixing the payment. The decision is right; only the text is weak.
   Fix (small, explainable): in `subscriptionDetail`, when `subscription != null` and
   `!grants`, return "Payment failed; access ended" for PAST_DUE or GRACE, and "Ended on
   {periodEnd}" for CANCELED or ACTIVE with a non-null periodEnd. Otherwise keep "No active
   subscription". If the spec's wording must stay, record this as an assumption instead.

3. **nit**: `EntitlementService.java:457` with `:652-657`. If no plan reaches the game's tier,
   `requiredPlanName` returns "a higher plan", and the line reads "Essential does not include a
   higher plan games". Fix: in `planDetail`, when the plan lookup is empty, return
   "{plan} does not include this game".

4. **nit**: `EntitlementService.java:386-390, 399`. With no plan and no override the line is
   "0 of 0 in use". If the user still has a live session (for example from before the
   subscription ended, not yet stale), it reads "1 of 0 in use". The spec asks for "0 of 0",
   so this is acceptable, but "No plan, so no sessions" would read better when `limit == 0`.

5. **nit**: `EntitlementService.java:65-66, 431-436, 480`. `periodEnd`, grace end and
   `licenseEnd` are exclusive (`isAfter` / `isBefore`) and formatted in UTC. An end at
   `2027-01-01T00:00Z` shows "until January 1, 2027", though access stops when that day
   begins, and US users see the UTC date. This is harmless for the demo data. A one-line
   comment saying the date is the UTC day the access ends would let Debra explain it on
   camera.

6. **nit**: `AccessExplainTest.java:52-57`. Problem: `Strictness.LENIENT` on the whole class
   switches off Mockito's unused-stub check for every test, not just for the shared `setUp`
   stubs. The given reason is acceptable: explain makes both `existsBy...` and `findFirstBy...`
   calls, and setUp stubs all three regions. Still, a test-specific stub that the code never
   reaches would now pass silently. That matters most in the `agrees_*` tests. Fix: keep the
   default strict mode and wrap only the setUp stubs in `lenient().when(...)`. This is the same
   number of lines and is easier to defend.

7. **nit**: `AccessCheckControllerTest.java` has no test for a SERVICE-role token. Security
   itself is correct: `SecurityConfig.java:74` uses `anyRequest().hasAnyRole("USER","ADMIN")`,
   so a SERVICE token gets 403, and the OpenAPI entry documents that 403. A test would pin it
   down; the other controllers' tests have one.

8. **nit**: `scripts/flow-check.sh:334`. The token extraction is sound. curl writes HttpOnly
   cookies as `#HttpOnly_localhost\t...`, which awk's whitespace split still reads as 7 fields,
   so `$6`/`$7` hold the name and value. `awk | tail -1` cannot hit SIGPIPE, because `tail`
   reads all of its input. One weakness: if `gf_token` is missing (for example, the 840-second
   token expired on a slow run), the curl sends `Bearer ` and the three checks fail with
   "not found \"allowed\":true", which hides the cause. Fix: after the awk line, add
   `[ -n "$token" ] || fail "access check: no gf_token in the cookie jar"`.

9. **nit**: `V9__region_display_name.sql`, `RegionCurrency.java`, `schema.sql`. These are
   correct, and the note only records that. The column is nullable, and the `UPDATE ... WHERE
   region_code` statements are safe on both a populated and an empty table. On a fresh
   database, V1 creates the table empty and `DataSeeder` then writes the names. Under
   `ddl-auto=validate`, the entity mapping (`String`, length 40, nullable) matches
   `VARCHAR(40) NULL`, and `schema.sql` matches. No change needed.

10. **nit**: `docs/api/subscription.openapi.json`. The entry matches the controller: GET, a
    required int64 `gameId`, and 200/400/401/403/404/503. Like the rest of the file it has no
    response `schema`, so it is consistent. No change needed.

## Checked and fine
- Security: the user comes only from the verified token (`@AuthenticationPrincipal`) and there
  is no `userId` parameter, so a caller sees only their own subscription, overrides and
  sessions. No token gives 401 (checked live). A SERVICE token gives 403.
- Read-only: `explain` calls only `find*`/`exists*` methods and `getAccessRules`, which only
  fills the in-memory rules cache, as play does. There is no `save`, no `recordPlay`, and no
  `session.end`/`seen`. The AC-4 tests cover this for both the granted and the denied case.
- A 404 or 503 from Catalog is raised before any repository read, the same as play.
- Style: Javadoc on every new method, learner comments, no `var`, no stream chains.

## Fixes (Claude Code, after the review)
1. **Agreement tests for risky cases:** added eight tests in `AccessExplainTest` that play and
   explain the same case and compare: override with a too-low plan, override without a plan at
   its session limit of 1, GRACE past 7 days, PAST_DUE, CANCELED past its period, ACTIVE without
   `periodEnd`, missing licence dates, missing region.
2. **Detail text:** a subscription that no longer gives access now says "Payment failed; access
   ended" (GRACE expired, PAST_DUE) or "Ended on {date}" (period over); spec and walkthrough
   updated.
- **Nits fixed:** the flow check fails with a clear message when `gf_token` is missing; the
  detail method's Javadoc says dates are UTC days and end moments are exclusive. **Left:**
  "a higher plan games" (no seeded tier lacks a plan); "1 of 0 in use" (only with a session
  left over from an ended plan; harmless); per-stub leniency (the class-wide setting is
  documented in the test); a SERVICE-token 403 test (`SecurityConfig` rule already tested for
  the other endpoints).
