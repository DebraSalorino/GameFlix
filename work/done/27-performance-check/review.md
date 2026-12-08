# Review: 27-performance-check

Independent review of `git diff main...run/27-performance-check` (commits 96edb52, 74bcb53, 2b6c888)
against `spec.md`, `idea.md` and `docs/conventions.md`.

What I ran: `java tools/LoadCheck.java http://localhost:1 http://localhost:1 http://localhost:1 http://localhost:1`
→ self-test line, `GameFlix is not reachable at http://localhost:1`, exit 1, no stack trace.
`work/active/27-performance-check/acceptance.sh` → 32 passed, 0 failed. I did not run the full load
check. I also checked the nearest-rank formula `ceil(p / 100.0 * n)` against the integer form
`(p * n + 99) / 100` for p = 95 and 99 and every n up to 2,000,000: they always agree, so floating
point does not shift a rank.

Verified as correct (no finding):
- Endpoint paths, bodies and statuses match the services: `POST /api/auth/register` 201
  (`RegisterRequest` username/email/password/region; `load_<epoch>_<i>` fits the username pattern,
  the password is 13 characters), `POST /api/auth/login` 200 with `accessToken` (`TokenResponse`),
  `POST /api/v1/subscriptions/checkout` 201 with `subscriptionId` (`CheckoutRequest` planId,
  interval `MONTHLY`, withdrawalAcknowledged), `.../{id}/payment-confirmation` 200 with
  `{"outcome":"PAID"}`, `POST /api/v1/sessions` 201 with `sessionId` (`StartSessionRequest` gameId,
  device ≤ 200), `DELETE /api/v1/sessions/{id}` 204 (`SessionController.endSession`).
- The header comment about `RATE_LIMIT_REGISTER_PER_IP` is accurate: the limit lives only in the
  frontend (`WebConfig` registers `RateLimitInterceptor` on `/login` and `/register`, POST only;
  default 3 an hour in `web-frontend/.../application.properties:29` and `compose.yaml:155`;
  `scripts/make-env.sh:27` writes 100). Auth has no request rate limit, only the failed-password
  lockout (`gameflix.lockout.*`), which this check never triggers.
- Only the POST is timed for play (`LoadCheck.java:355-357`); the DELETE is outside the timing.
- The percentile method is nearest-rank and the self-test checks the 95th and the 99th.
- Per-user time lists: each list is created before `submit` (happens-before via the executor) and
  written by exactly one virtual thread. `createUsers` reads results through `Future.get()`, which
  gives happens-before.
- No `var`, no `package`, only `java.*` imports; HttpClient is shared, HTTP/1.1, 5 s connect and
  10 s request timeouts; bodies are read in full (`discarding()` / `ofString()`), so the time covers
  the whole response.
- `PERFORMANCE.md` numbers equal `docs/evidence/load-check.txt` (requests, errors, p95/p99,
  verdicts). There is no Hikari or pool setting in any `application.properties` or in
  `compose.yaml`, so "Spring Boot's default of 10" is true. `CatalogClient` caches access rules for
  60 s in Subscription (step 1 is right). `recordPlay` is a synchronous call (step 4 is right).
  `tools/LoadCheck.java` has not changed since 74bcb53, so the evidence header is accurate.

## Findings

1. **should-fix**: `docs/PERFORMANCE.md:33-44`, `docs/TECH_DEBT.md:35` (TD-28). The stated reason
   leaves out the cause that is easiest to check in the code: `play_session` has **no index on
   `user_id`** (`subscription-service/.../db/migration/V1__init.sql:43-52`, V6 adds columns only;
   no later migration adds a key). Condition 5 (`EntitlementService.underSessionLimit`, line 409)
   calls `findByUserIdAndEndedAtIsNullOrderByStartedAtDesc` on every start. Without the index,
   each call reads the whole table. The run itself inserts a row per start (about 19,000) and DELETE
   only sets `ended_at`, so the table grows *while* it is measured, and every later run starts with a
   bigger table. `subscription` has no `user_id` index either (only the `plan_id` foreign key),
   which matters less because it is small. This also explains the "earlier trial run" (line 28):
   it ran on a smaller table and was faster, so the difference is not only laptop noise. Fix:
   in PERFORMANCE.md, list "no index on `play_session.user_id`, and the table grows by one row per
   play" as a likely reason, change "an index check on the active-session count query" to "add an
   index on `play_session(user_id, ended_at)`" (it is a list query counted in Java, not a count
   query), and say the trial run came first on a smaller table. Add the index to TD-28's
   "how to repay". Do not add it in this run, because tuning is out of scope.

2. **should-fix**: `docs/PERFORMANCE.md:40-42`. "Requests queue for a connection" is stated more
   firmly than the code supports, and the explanation is incomplete. `startSession` is not
   `@Transactional` and `spring.jpa.open-in-view=false`
   (`subscription-service/.../application.properties:37`). Each repository call therefore borrows a
   connection only for its own query and returns it straight away. The synchronous Catalog call
   holds no Subscription connection. The untimed `DELETE` of every loop also writes (it sets
   `ended_at`) and competes for the same pool and table, so "It is the only target that writes"
   (line 33) is only true of the timed part. Fix: say that each of the four or five short queries
   borrows a pooled connection separately, that the untimed DELETE adds one write per start, and
   that pool waiting was not measured (it is a hypothesis). TD-28 states the cause as fact ("under
   100 concurrent players the entitlement check misses ..."): add "likely" and name the missing index
   (finding 1).

3. **should-fix**: `tools/LoadCheck.java:293-323`. The `int[] errorsPerUser` and the per-user
   lists are read after `try (ExecutorService ...)` closes. `ExecutorService` documents
   happens-before only up to `Future.get()`. `close()`/`awaitTermination` is not documented to give
   it. In JDK 21 it does in practice (termination is signalled through a `CountDownLatch`), but
   Debra cannot point to a documented guarantee when asked on camera why this is safe, and the
   comment at line 285 explains only why no lock is needed *while* measuring. Fix (simplest to
   explain): keep the `Future<?>` from each `executor.submit(...)` in a list and call `get()` on
   each before summing, with the comment "Future.get() guarantees we see everything the task
   wrote". Alternatively, have each task return its own `Measurement`-like record through a
   `Callable`.

4. **nit**: `tools/LoadCheck.java:221-224, 592-597`. A setup failure caused by the network prints
   only the root cause's message, with no step and no user (for example `Setup failed: Connection
   refused` or `request timed out`), and `getMessage()` can be `null` for some IO exceptions. An
   HTTP failure prints the status but not Auth's or Subscription's reason (for example a 400
   validation message or a 409 "Choose a profile first"). Fix: in `rootMessage`, fall back to
   `cause.getClass().getSimpleName()` when the message is null; in `requireStatus`, append the
   first 200 characters of `response.body()`. In `createUser`, the network calls could be wrapped
   so that the step name is included, but this is optional.

5. **nit**: `tools/LoadCheck.java:249-253, 351-365`. Nothing checks that the token carries a
   profile. If it did not (for example, a future change to REQ-ACC-040), every play would answer
   409 and the report would show about 100% errors and MISS. That is correct, but it would not say
   why. Fix (optional): after setup, start and end one session for user 0 and fail setup with
   `Setup failed: play answered <status>: <body>` if it is not 201. Or leave this alone and rely on
   the error count.

6. **nit**: `tools/LoadCheck.java:301-310, 362-365`. When `jsonNumber` or the DELETE throws after a
   successful POST, the `catch` in `drive` records a time measured from `start` in `drive`, which
   includes the parse and the DELETE. That entry then goes into the play percentiles. It only
   happens on an error, which already makes the line MISS, so the effect is cosmetic. Fix
   (optional): one comment saying that error times are kept in the percentiles.

7. **nit**: `tools/LoadCheck.java:451-457`. `reachable` treats any status as "answers", so a
   service whose health is DOWN (503) passes the check and the run fails later as `Setup failed`.
   This matches the spec ("answers"), so a comment is enough: "any status, even 503, means
   something is listening".

8. **nit**: `tools/LoadCheck.java:123-129`. `Request.run()`'s Javadoc has only `@return`/`@throws`
   and no sentence saying what it does (conventions: "what it does"). Fix: add "Sends the request
   and says whether the status was the expected one."

9. **nit**: `docs/PERFORMANCE.md:23` / `assumptions.md` 4. The plans list is the cheapest
   endpoint there is (public, no token, a few rows), so its 10 ms p95 says little about "ordinary
   API requests" in general, such as signed-in reads like `GET /api/v1/subscriptions/current`. Fix:
   add one sentence under the table saying this is a light public read and signed-in API calls
   were not measured.

10. **nit**: `docs/PERFORMANCE.md:28-30`. The earlier trial run's numbers cannot be checked,
    because no evidence was saved. Fix: keep the sentence, but say it was not saved and give the
    reason it was likely faster (finding 1), or remove it.

11. **nit**: `docs/PERFORMANCE.md:54`. "Each run adds 100 test accounts with subscriptions" leaves
    out that each run also leaves about 19,000 `play_session` rows and about 19,000 Catalog
    play-history rows (ended, never deleted). Those rows slow the next run (finding 1) and fill the
    test users' history. Fix: mention them and recommend `scripts/demo-reset.sh` before a run
    that is meant to be compared.

12. **nit**: `work/active/27-performance-check/plan.md:7-8`. Step 4 promises "TECH_DEBT TD-05/TD-08
    notes" and a "README pointer". Neither is in the diff: TD-05 and TD-08 are unchanged and
    README.md has no link to PERFORMANCE.md. Fix: add one clause to TD-05 ("measured p95 146 ms
    with 12 games, run 27") and a README link, or say in `result.md` that run 28 (release
    documents) does them.

13. **nit**: `docs/VERIFICATION.md:64` points at `work/done/27-performance-check/acceptance.sh`,
    which does not exist until the run folder is moved. Fix: none if the move happens at merge,
    as in earlier runs; check it after the move.

14. **nit**: `tools/LoadCheck.java:281`. `name.trim()` leaves the inner padding, so the progress
    lines read `Driving catalog search  GET ...` with two spaces. This is cosmetic. Fix (optional):
    `name.replaceAll(" +", " ")`, or keep separate label and path fields.

No blockers. The spec's contract and AC-1 to AC-5 are met, and the endpoint calls are correct. The
main gap is that the written reason for the miss leaves out the missing `play_session.user_id`
index, which the code shows plainly (findings 1 and 2).

## Fixes (Claude Code, after the review)
- Should-fix 1: fixed. PERFORMANCE.md and TD-28 name the missing `user_id` indexes on `play_session`
  and `subscription` as the most likely main cause, with the measured row count before the run and
  the trend across three runs (`docs/evidence/load-check-earlier-runs.txt`).
- Should-fix 2: fixed. Pool waiting is "may add time, not measured"; the untimed end's write is named.
- Should-fix 3: fixed. Each virtual user returns its times and errors from its task
  (`runOneUser` → `UserResult`), collected with `Future.get()`.
- Nits fixed: setup errors carry the step, status and the short error body; a missing message prints
  the exception type; the token is checked for `profileId`; a failed session end keeps the start's
  time; `Request.run` Javadoc; labels without double spaces; the plans-list caveat; earlier runs
  saved; TD-05 and TD-08 notes; rows left behind documented. The final numbers were re-measured with
  the fixed tool.
- Not changed: a health check answering 503 counts as reachable (something answered; the run then
  reports errors); the README link comes with run 28's README rewrite.
