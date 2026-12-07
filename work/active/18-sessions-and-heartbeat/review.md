# Review: 18-sessions-and-heartbeat

Independent review of `git diff main...HEAD` (branch `run/18-sessions-and-heartbeat`, head e35554f)
against `spec.md` (contract, AC-1..AC-5), `idea.md`, `assumptions.md`, SPEC-R2 7.6 / 8.2 / 8.4 / 8.5,
D-98 (and D-08, D-21), rules E-3 / E-6, `docs/architecture.md`, `docs/conventions.md`.

What I ran:
- `work/active/18-sessions-and-heartbeat/acceptance.sh`: 10 passed, 0 failed, 0 skipped.
- `./mvnw -B -q test` in `subscription-service` (177 tests, 0 failures) and `web-frontend` (178, 0).
- Live, against the running stack (13 requests): registered a throwaway US user, subscribed to
  Premium through the simulated checkout, played Ember Wastes Run with a Chrome/macOS User-Agent.
  The page had `<script src="/js/heartbeat.js" defer data-session-id="50" data-interval-seconds="60">`
  and `<p id="heartbeat-status" role="status">`. `POST /play/sessions/50/heartbeat` returned 200
  `application/json` `{"sessionId":50,"lastSeenAt":...}`. Session 999999 returned 404
  `{"message":"Session not found"}`. `abc` returned 400. The account table showed the profile name,
  "Chrome on macOS", started and last seen.
- Read-only SQL: V6 is applied. `play_session` has 19 STALE, 5 USER_ENDED and 25 NULL `end_reason`
  rows (23 of those were ended before V6), so `closeStale` runs live.
- A standalone SpEL check with the project's own `spring-expression` 7.0.9 jar (for finding 1).

Checked and found correct:
- `startSession` checks the profile before calling Catalog, saves the session, and only then calls
  `recordPlay`. Catalog's 409 cannot happen because the profile is already required. Only the
  exception class is logged.
- `heartbeat` checks in the spec's order (404, then 403, then 409 using `isActive`, then the Catalog
  rules where a 503 leaves the session alone, then the shared `checkConditionsOneToFour`). It does
  not check the session limit. After an upgrade or downgrade it judges by the current plan.
- `closeStale` uses `now − stale-seconds` with a strict `Before`. This agrees with `isActive`
  (`isAfter`): a session exactly at the edge is inactive and is closed on the next run.
- The V6 migration matches `schema.sql`.
- `document.currentScript` is set while a deferred classic script runs. The HTML spec sets it for
  every classic script and leaves it null only for module scripts and callbacks. It is read
  synchronously inside the IIFE, so it is not null. `timer` is hoisted and assigned before the
  first beat.
- The script uses `textContent`, so a message passed through from Subscription cannot inject HTML.
  The route answers `application/json`. `fetch` sends the SameSite=Strict cookie to the same origin.
- `RefreshInterceptor` also runs for the heartbeat route. A refresh during the fetch sets new
  cookies on the fetch response, and the browser stores them. Auth keeps the selected profile on
  refresh.
- The test fixtures were changed (a profile on `US_USER`, a new `startSession` argument, a
  `LifecycleJob` constructor argument) without weakening the tests. The `lenient()` stub in the
  "all pass" heartbeat test still fails if the session limit were checked.

## Findings

1. **should-fix**: `web-frontend/src/main/resources/templates/account.html:91`.
   `${profileNames[s.profileId] ?: '—'}` throws when `s.profileId` is null. SpEL's `Indexer`
   asserts that the index is not null. I ran the same expression with spring-expression 7.0.9 and
   got `IllegalStateException: No index`, which the Elvis operator cannot catch. So the account page
   fails with a template error whenever a listed active session has no profile. That is the "older
   sessions show —" case that `spec.md` (Account page row) and `assumptions.md` #7 promise.
   In practice it happens for up to 180 seconds after deploying V6 (pre-V6 sessions that are still
   open), and in any future path that creates a session without a profile. No test covers it:
   `SessionsPagesWebTest` only renders a session that has a profile.
   Fix: guard the lookup, e.g. `${s.profileId != null and profileNames[s.profileId] != null ? profileNames[s.profileId] : '—'}`,
   or resolve the name in the controller. Add a web test with `profileId` null.

2. **should-fix**: `EntitlementService.java:135` and `:164`, and `static/js/heartbeat.js:21-29`.
   A game that leaves the catalog does not end the session, although the Javadoc says it does
   ("a game that left the catalog ends the session"). Catalog answers 404 for any game that is not
   PUBLISHED or has no tier in effect (`GameService.getAccessRules`). `CatalogClient` turns that
   into `ApiException` 404 "Game not found", so the session is neither ended nor given an
   `end_reason`. The frontend passes the 404 through, and the script ignores every status except
   403, 409 and 401. The page keeps showing "Now playing" and the status element stays empty. The
   script also keeps posting every 60 seconds, getting a 404 each time, for as long as the tab is
   open. Meanwhile the session quietly goes stale and is closed as STALE.
   The SPEC table does not cover this case, so at least fix the Javadoc. Either decide the case
   (log a decision, for example end the session and answer 409 or 403), or have the script stop and
   show a message on any other 4xx.

3. **nit**: `static/js/heartbeat.js:23`. The 403 branch's `response.json()` promise is not
   returned, so the outer `.catch` does not cover it. If a 403 has no JSON body (for example a
   Spring Security 403 with an empty body), the rejection goes unhandled, `stop` is never called,
   and the script keeps beating. If the JSON has no `message`, the status shows "undefined".
   Return the inner promise and fall back to a fixed text.

4. **nit**: `EntitlementService.java:174-175` against `endSession` (`:297`). There is no
   `@Version` and no conditional update, and `spring.jpa.open-in-view=false`, so the heartbeat saves
   (merges) a copy that was loaded before its Catalog call (up to 2 + 5 seconds). If the user presses
   "End" in that window, the merge writes `ended_at = NULL` and `end_reason = NULL` back over the
   end, and the ended session comes back to life. It then counts against the limit until it goes
   stale and is closed as STALE instead of USER_ENDED. The chance is low and it fixes itself, but it
   breaks "an ended session cannot be revived". The same lost update can happen between `closeStale`
   and an `endSession` at the same moment, but there it is harmless. Either add
   `@Version private Long version;` with an `OptimisticLockingFailureException` → 409, or record it
   in KNOWN_LIMITATIONS.

5. **nit**: `EntitlementService.java:205-209`. `endAllSessions` also ends sessions that are already
   stale but not yet closed by the job, and labels them USER_ENDED. The spec says "ends all of the
   caller's active sessions". Either check `isActive` (and leave stale ones to `closeStale`) or
   accept the label and note it.

6. **nit**: `EntitlementServiceTest.java:837` (`closeStale_endsIdle181_leavesIdle179`). The
   repository is a mock that returns only the 181-second session, so "leaves the 179-second one"
   cannot fail. The test really proves only the moment passed to the query (now − 180 s). Nothing
   tests the derived query `findByEndedAtIsNullAndLastSeenAtBefore` against a database (the live
   STALE rows show that it works). Either reword the test comment to claim only what it proves, or
   add a `@DataJpaTest` like `AuditLogRepositoryTest`.

7. **nit**: `scripts/flow-check.sh:285-295`. In `check_heartbeat_and_history`, the history
   assertion ("Ember Wastes Run" on `/history`) does not isolate this check, because `check_play`
   already played Ember Wastes Run and recorded that play. It still proves that plays are recorded,
   so it is not a false PASS of REQ-CAT-008. If `session_id` comes back empty, the POST goes to
   `/play/sessions//heartbeat`, and that cannot contain "lastSeenAt", so that path cannot pass
   falsely either.

8. **nit**: Records and comments that are now out of date:
   - `README.md:103` still says "Play sessions expire 180 seconds after they start ... (there is no
     heartbeat)". The rest of that README list is release 1 too.
   - The `PlaySession.java:18-20` class Javadoc still says "so a heartbeat endpoint can later just
     update it", and does not mention profile, device or `end_reason`.
   - The `SubscriptionPageController.json(...)` helper (`:433`) has a Javadoc with only `@param`
     and `@return` and no sentence saying what it does (conventions: "what it does").
   - The heartbeat route reads the token on the server so the script never sees it. That is a
     security decision (D-98's rejected alternative) but carries no `// SECURITY:` comment.

9. **nit**: `SubscriptionPageController.java:376`. All other 4xx answers (400, 404, 429) are passed
   through with Subscription's body, not only 403 and 409. That is harmless and arguably better
   than the spec's narrower wording, but it is not documented in the walkthrough, and together with
   finding 2 it means the script silently ignores them.

No blockers. Findings 1 and 2 should be fixed before the run is marked done. Finding 1 is a crash on
a case the spec explicitly promises. Finding 2 is a wrong claim in the Javadoc and leaves a page that
silently keeps posting.

## Resolution (by the builder, after the review)
1. Fixed: the template checks `s.profileId != null` before the map lookup; test
   `account_sessionWithoutProfile_showsDash`.
2. Fixed and decided (D-98 updated): a 404 from Catalog during a heartbeat means the game is no
   longer published at all, so the session ends as LICENSE_EXPIRED ("This game has left the
   GameFlix catalog.") and answers 403; test `heartbeat_gameNoLongerPublished_endsAsLicenseExpired`.
   The script now also stops on any other 4xx.
3. Fixed: the 403 branch returns its promise, tolerates a body without JSON or message, and falls
   back to "You cannot play this game right now." The script is 37 lines.
4. Recorded in KNOWN_LIMITATIONS: no version column on `play_session`, so an "End" pressed during a
   heartbeat's Catalog call can be overwritten; the session then goes STALE within 180 seconds.
5. Fixed: `endAllSessions` ends only active sessions; stale ones are left for `closeStale`.
6. Fixed: the test comment now claims only the moment passed to the query and the handling.
7. Noted; no change (no false PASS).
8. Fixed: README limitations list, `PlaySession` Javadoc, the `json` helper's Javadoc, a
   `// SECURITY:` comment on the heartbeat route.
9. Fixed: the route's comment and the walkthrough say every 4xx is passed through and stops the script.
