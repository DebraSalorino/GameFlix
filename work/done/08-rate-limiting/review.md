# Review: 08-rate-limiting

Reviewer: independent code review (Claude Code subagent), 2026-12-07.
Scope: `git diff main...HEAD` on `run/08-rate-limiting`, against `spec.md` (contract, AC-1 to AC-5),
`idea.md`, `assumptions.md`, SPEC-R2 section 5, D-87, D-88, `docs/conventions.md`.

What I ran:
- `cd web-frontend && ./mvnw -q test`: green. Surefire reports show 35 tests, 0 failures,
  including `RateLimiterTest` (7) and `RateLimitWebTest` (4).
- `work/active/08-rate-limiting/acceptance.sh`: 22 passed, 0 failed, 0 skipped.
- 6 read-only GETs against http://localhost:8081: `/login` 200, `/login;jsessionid=abc` 200 (the
  sign-in form), `/%6Cogin` 200, `/register;x=1` 200, `/login/` 404, `/LOGIN` 404.
- I did not run `scripts/verify.sh` (AC-5 names it), so I did not check that part of AC-5.
- `.env` has all three `RATE_LIMIT_*` keys. I checked key names only, not values.

## Findings

### 1. Blocker: the limits can be bypassed with a path parameter or an encoded path
`web-frontend/src/main/java/com/gameflix/web/RateLimitInterceptor.java:69` and `:85`

What is wrong: `preHandle` compares `request.getRequestURI()` with `"/login"` and `"/register"`
using `equals`. `getRequestURI()` returns the raw URI: it is not decoded and it keeps path
parameters. Spring MVC's path matching does decode the path and ignores `;...` path parameters.
So for `POST /login;jsessionid=x` or `POST /%6Cogin`:
- `WebConfig`'s `addPathPatterns("/login", "/register")` matches, so the interceptor runs.
- The `equals` check is false, so nothing is counted and `preHandle` returns true.
- `AccountPageController` then handles the request as a normal sign-in.

The GETs above show that Tomcat and Spring route `/login;jsessionid=abc`, `/%6Cogin` and
`/register;x=1` to the real form handlers. The web frontend has no Spring Security
`StrictHttpFirewall` to reject them. I did not send a POST, to stay read-only. The bypass follows
from that routing and from the raw `getRequestURI()`.

Why it matters: any script can get around REQ-SEC-007 to 009 by adding `;a=1` to the form action.
The feature then protects nothing.

Fix (pick one):
- Register two interceptor instances, or two path-specific registrations, and let Spring's
  matcher decide.
- Compare `request.getServletPath()`, which is decoded and has path parameters removed.
- Use `ServletRequestPathUtils.getParsedRequestPath(request).pathWithinApplication().value()`.

Then add a `RateLimitWebTest` case that posts to `/login;jsessionid=x` and expects it to be
counted.

### 2. Should-fix: an attempt refused by the address limit is still counted against the account
`RateLimitInterceptor.java:72-82`

What is wrong: the per-account `tryAcquire` runs first and records the attempt. If the
per-address `tryAcquire` then refuses, the request gets a 429, but the account key has already
counted it.

Why it matters: this breaks D-88 and assumption 2 ("A refused attempt is not counted, so waiting
out the window always works"). A client blocked by the address limit keeps filling up the
victim's account bucket with requests that never reach Auth. No test covers the case. It also
gives the wrong behavior on camera if someone asks "what is counted?".

Fix: check both limits before recording either one. For example, check the address first and
the account second, and accept that an account refusal still uses an address slot. Or add a
`wouldAllow` peek. Write down whichever order is chosen, and test it.

### 3. Should-fix: the limiter's memory grows without bound, and this is not documented
`web-frontend/src/main/java/com/gameflix/web/RateLimiter.java:30`, `:49`, `:70`

What is wrong: map entries are never removed. `forgetOld` empties a deque but leaves its key in
the map. The `login-account:` key comes straight from the attacker's input: any email string, of
any length up to Tomcat's POST size limit. Every distinct email posted creates a permanent entry.
`minutesUntilAllowed` also creates an entry through `computeIfAbsent`. `KNOWN_LIMITATIONS.md` and
TD-17 mention restart and per-container counts, but not growth.

Why it matters: a script that posts unique, long emails to `/login` raises the frontend's heap use
until it restarts or runs out of memory. The address limit does not stop this: a refused address
attempt still adds the account key first (see finding 2), and the 30-per-address limit is shared
behind the Compose gateway anyway.

Fix: at minimum, add a TD entry. Better:
- Cap the email length used in the key, or use the email's hash as the key.
- Remove a key when its deque is empty. Do this atomically, with
  `attempts.compute(key, ...)` / `computeIfPresent`, not with a plain `remove`. A plain remove
  would break the current lock-on-the-deque scheme: a thread could still hold the old deque.

### 4. Should-fix: no `// SECURITY:` markers in the new security code
`RateLimitInterceptor.java` (whole file), `RateLimiter.java` (whole file)

What is wrong: `conventions.md:39` and CLAUDE.md say "Mark each security decision with
`// SECURITY:`". The only marker in this run is in `application.properties`. The decisions that
need one have no marker:
- only POST counts;
- the email is lower-cased so letter case cannot dodge the limit;
- the controller and Auth are not reached;
- refused attempts are not recorded.

Why it matters: this breaks the project's commenting rule. These are the lines Debra will be
asked to explain.

### 5. Nit: `RefreshInterceptor` can still call Auth on a refused request
`WebConfig.java:41-43`, `RateLimitInterceptor.java:17`, `docs/walkthroughs/rate-limiting.md`
step 4

What is wrong: `RefreshInterceptor` is registered first. For a POST `/login` from a browser whose
access cookie has expired but whose refresh cookie is still valid, it calls `authClient.refresh`
before the rate limiter refuses. The Javadoc says "neither the controller nor the Auth Service is
called". That is true for sign-in, not for every Auth call. The behavior is harmless; the wording
is too strong.

Fix: either register the rate-limit interceptor first, or say "Auth's login/register is never
called".

### 6. Nit: rounding up drops fractions of a second
`RateLimiter.java:78`

What is wrong: `Duration.toSeconds()` truncates. With `Clock.systemUTC()`, which has sub-second
precision, a wait of 14 min 0.4 s shows "14 minutes", and a retry at exactly 14 minutes is
refused again. The tests use whole seconds, so they do not show this.

Fix: round up from `toMillis()` or `toNanos()`.

### 7. Nit: `flow-check.sh` says it registers once, but it posts `/register` three times
`scripts/flow-check.sh:19-22` against `check_register` (lines 158-168)

What is wrong: one run posts `/register` three times: a field error, a success, and a 409
duplicate. Every submission counts (D-88), so at the SRS value of 3 a single run uses the whole
hourly budget. The header says it "registers 1 account". The stated values (100) are fine; the
explanation is not accurate.

### 8. Nit: test gaps against the contract
`web-frontend/src/test/java/com/gameflix/web/RateLimitWebTest.java`

The following are not tested:
- The template's singular branch ("Try again in 1 minute.").
- A blank or missing `email` on `POST /login`: only the address limit should apply.
- `signedIn` on the 429 page.
- Findings 1 and 2. These would have caught real defects.

AC-2 and AC-3 are proved soundly: `verify(authClient, times(3)).register(...)`,
`verify(..., times(15)).login(...)` and `verify(..., times(30)).login(...)` show that Auth is not
called on the refused request. The case-insensitivity check (the 16th request uses
`Debra@Example.test`) is real.

## Checked and found fine
- Thread safety: `computeIfAbsent` on a `ConcurrentHashMap` returns one deque per key, and every
  read or change of that deque holds its lock. This is correct as long as keys are never removed;
  see finding 3 if removal is added.
- Window boundary: an attempt exactly `window` old is dropped (`!isAfter(windowStart)`), as the
  contract says. `afterTheWindow_attemptsPassAgain` and `oneSecondBeforeTheWindowEnds_stillLimited`
  test both sides.
- 429 handler: status 429; `signedIn` is set explicitly, which is needed because
  `@ModelAttribute` methods do not run for exception handlers; the page shows only the minutes;
  nothing is logged or leaked. No conflict with the 401 handler, because the exception types do
  not overlap.
- `POST /logout` is not limited. It is outside the path patterns, as the contract says.
- `/login/` and `/LOGIN` return 404, so neither is a bypass.
- Template: header, nav, main and footer landmarks come from the shared fragments; there is a
  title and an h1; `role="alert"` and the inline style match `error.html`; "1 minute" is handled.
- Environment:
  - `.env.example` and `compose.yaml` both use 15, 30 and 3.
  - `make-env.sh` appends missing keys without printing values; the bash comments inside the
    array are valid.
  - Property defaults are 15, 30 and 3, each with a comment.
  - This all matches D-87.
- `RefreshFlowWebTest`: only the `@Import` list grew. No assertion was changed or weakened. The
  `Clock` comes from `WebFrontendApplication`, which the slice loads.
- Records: the walkthrough, KNOWN_LIMITATIONS row (and removal from the deferred table), TD-17,
  VERIFICATION row, CHANGELOG line, PROMPT_JOURNAL P-06, and D-87/D-88 are all present and
  consistent. The exceptions are the missing memory-growth note (finding 3) and the "Auth is never
  called" wording (finding 5).

## Resolution (by the builder, after the review)
1. Fixed (blocker): the interceptor compares `UrlPathHelper.defaultInstance.getLookupPathForRequest`
   (decoded, `;...` removed, as Spring routes). Test `pathParameter_isCountedLikeThePlainPath`.
2. Fixed: both login limits are checked with the new `RateLimiter.wouldAllow` (counts nothing)
   before either is counted. Tests `refusedByAddress_doesNotCountAgainstTheAccount`,
   `wouldAllow_countsNothing`. D-88 updated (still pending).
3. Fixed: every change to a key's queue happens in `ConcurrentHashMap.compute`/`computeIfPresent`;
   an empty queue removes its key; every 1000 calls a sweep removes keys idle for an hour; email
   keys are cut to 254 characters. Remaining cost noted in TD-17.
4. Fixed: `// SECURITY:` markers on the POST-only rule, the routed path, check-then-count, the
   email key, and "Auth is not reached"; the refused-not-counted rule in `tryAcquire`'s Javadoc.
5. Fixed: the rate-limit interceptor is registered first; Javadoc says "sign-in or registration".
6. Fixed: rounding from milliseconds. Test `minutesUntilAllowed_roundsUpFractionsOfASecond`.
7. Fixed: flow-check header says the form is posted 3 times per run.
8. Partly: findings 1 and 2 now tested. The "1 minute" wording and `signedIn` on the 429 page are
   not tested in the slice (the fixed clock makes 1 minute awkward to reach); left as is.
