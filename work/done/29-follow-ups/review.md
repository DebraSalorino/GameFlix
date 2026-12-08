# Review: 29-follow-ups

Independent review of `git diff main...run/29-follow-ups` against `idea.md`, `spec.md` and
`docs/conventions.md`. Reviewer ran `work/active/29-follow-ups/acceptance.sh` (61 passed, 0 failed)
and `./mvnw -B -q test -Dtest=GameServiceTest` in catalog-service (50 run, 0 failures). Read-only
queries on the running stack: V8 is applied (`flyway_schema_history` version 8 success), both
indexes exist with the right column order, `GET /api/v1/games?q=embr+was` returns Ember Wastes
Run, and `printenv GAMEFLIX_JOBS_ENABLED` prints `true` in auth and subscription and nothing in catalog.

Verdict: the search change and the migration are correct. One blocker (the new `.env` key
overrides the test profile and the RUNBOOK's outside-Docker command), and one should-fix (the
performance claims give the indexes more credit than the evidence supports).

## Findings

1. **Blocker: `scripts/make-env.sh:32` (with `scripts/with-env.sh:22-24`, `.env.example:42`, `docs/RUNBOOK.md:98`).**
   Writing `GAMEFLIX_JOBS_ENABLED=true` into `.env` has two side effects outside Compose:
   - `scripts/verify.sh:33` runs `scripts/with-env.sh auth ./mvnw -B -q verify`, and `with-env.sh`
     exports everything in `.env`. Spring maps the environment variable `GAMEFLIX_JOBS_ENABLED` to
     `gameflix.jobs.enabled`, and environment variables outrank `application-test.properties:19`
     (`gameflix.jobs.enabled=false`). So with the key in `.env`, `SchedulingConfig`'s
     `@ConditionalOnProperty` is true in the auth integration tests. `AccountDeletionJob`
     (`fixedDelay`, no initial delay) then runs at every test context start against `auth_test`,
     racing `AccountDeletionApiTests`. This is hidden today only because Debra's current `.env` does
     not have the key (checked: 0 matches), since `make-env.sh` has not been run again. A fresh
     clone (the README path, D-58) or the next `make-env.sh` run adds it.
   - The RUNBOOK command `GAMEFLIX_JOBS_ENABLED=false scripts/with-env.sh subscription ./mvnw
     spring-boot:run` stops working. `with-env.sh` sources `.env` with `set -a`, so the `true` in
     `.env` replaces the caller's `false`.

   Fix: drop `"GAMEFLIX_JOBS_ENABLED=true"` from `NON_SECRET_DEFAULTS` in `make-env.sh`. Compose's
   `${GAMEFLIX_JOBS_ENABLED:-true}` already supplies the default. In `.env.example`, comment the
   line out (`# GAMEFLIX_JOBS_ENABLED=false` to switch the jobs off). Update spec.md's contract row,
   acceptance.sh (lines 13-14 and `check_env_example`) and the README row ("make-env.sh writes: not
   written; Compose uses true"). As an extra guard, you could also put
   `properties = "gameflix.jobs.enabled=false"` on the auth `@SpringBootTest` classes, because
   inline test properties outrank environment variables. Confirm with
   `GAMEFLIX_JOBS_ENABLED=true scripts/with-env.sh auth ./mvnw -q test -Dtest=AccountDeletionApiTests`
   and check the log for the job's run. This was not run here.

2. **Should-fix: `docs/PERFORMANCE.md:84-95`, `CHANGELOG.md:10`, `docs/TECH_DEBT.md:35`, `docs/STATUS.md` (row 29 and "Resolved" bullet).**
   The numbers match the evidence exactly: 92/12/96/116/159, and on the second run
   93/10/71/109/147. "Twice as fast" (236→116, 309→159) is arithmetically right but compares
   different environments. Targets that never touch the indexes also got about 1.6 to 2x faster:
   search went 153 (run A, a few hundred rows) → 92, and the page 185 → 96. Throughput also changed:
   search had 20,503 requests in run 27 and 62,378 in run 29. Like-for-like on table size, the play
   numbers go from run A at a few hundred rows (145 ms) to run 29 fresh (116 ms), and from run B at
   about 26,700 rows (202 ms) to the second run at 32,298 rows (109 ms). Play's ratio at about 30k
   rows (0.54) is close to search's environment-wide ratio (0.6 to 0.64). The supported claims are:
   (a) p99 now passes; (b) with the index, table growth no longer slows play (116 → 109 ms from 0 to
   32k rows, compared with 145 → 202 → 236 ms without it). The speed-up of the whole stack is not
   explained. The reset cannot account for search (search reads only `game`, 12 rows), so "The reset
   also emptied the other tables ... that explains part of the gain on every target" (lines 92-93)
   is a guess presented as fact.

   Fix: in PERFORMANCE, lead with (b) and compare it with the run A/B/final trend table instead of
   only "45,727 rows gave 236 ms". Say that every target was faster in run 29 for reasons not
   measured, so the index's own share of the 236 → 116 gain is uncertain, and change "that explains
   part of the gain" to "may explain part; not measured". In CHANGELOG, write "Starting a game no
   longer slows down as sessions pile up (new `user_id` indexes), and its p99 now meets 250 ms",
   without "twice as fast". In TD-28, keep the numbers but attribute them to "after the indexes and
   a reset".

3. **Nit: `docs/PERFORMANCE.md:73`.** It says "23:10 EST", but the evidence header
   (`docs/evidence/load-check-after-indexes.txt:1`) says 23:12. Fix: use 23:12.

4. **Nit: `docs/evidence/load-check-after-indexes-second-run.txt:1-2`.** Two header lines say almost
   the same thing (stack not reset, 32298 rows before). Fix: keep one. Also add the commit, as the
   first file has.

5. **Nit: `docs/TEST_REPORT.md:5`.** "Commit tested: `b1d2dc9` (run 28), plus run 29's five search
   tests" names no commit where 943 tests were actually run together. Fix: at close, name the
   commit of run 29's final full `scripts/verify.sh`. Also check that 146 flow checks matches that
   run's output.

6. **Nit: `docs/STATUS.md:6`.** It says backlog runs 01 to 29 are done while row 29 says "active".
   `VERIFICATION.md`, `PROMPT_JOURNAL.md` P-10 and STATUS row 29 point to
   `work/done/29-follow-ups/...`, which does not exist yet. Fix: none now. At close, make sure the
   folder is moved, `result.md` written and row 29 and the backlog set to done, as planned.

7. **Nit (information only): other unindexed per-user columns.** `information_schema` shows that
   every column named `user_id` in auth, catalog and subscription now leads an index, so the V8
   comment and AC-3 hold. Three columns remain unindexed: `audit_log.actor_user_id` (all three
   schemas), `play_session.profile_id` and `refresh_token.selected_profile_id`. No repository
   method looks rows up by them (the audit pages read by `occurred_at`; the `selected_profile_id`
   update also filters by the indexed `user_id`), so they are fine. Not per-user, but related: the
   lifecycle job's `findByEndedAtIsNullAndLastSeenAtBefore` and `findByStatusAndPeriodEndBefore`
   scan whole tables (67k `play_session` rows now, every 5 s locally). Fix: none needed. Optionally
   add one line to TD-28 or TD-05 style debt.

8. **Nit: `catalog-service/src/test/java/com/gameflix/catalog/GameServiceTest.java:742-801`.** The
   tests are right and the old ones still pass unchanged: "was ru" 2, "embr" 1, "drifd" 1, "drfd" 0,
   "cartograhpers" 1, "sun" 0, "!!!" 0. No test pins "a word that is a word start beats its typo
   level" or duplicate words ("was was" → 2). The code handles both correctly: `wordLevel` checks
   word starts first, and duplicates just repeat the same level. Fix: optional, one test such as
   `searchScore(EMBER, "was was")` → 2.

## Checked and found correct (no finding)
- `GameService.searchScore` / `wordLevel` (`GameService.java:367-427`): 4 and 3 are unchanged on
  the whole query. Each word gets its best level (2, then 1, then 0). Any 0 returns 0, otherwise the
  score is the minimum. Empty words cannot occur (`words` drops them; a punctuation-only query
  returns 0 before scoring). For a 1-3 letter word, a typo match equals an exact match, which is
  already a word start, so `allowedTypos` 0 changes nothing. The result is a strict superset of the
  old matches, with the same scores for all old 2-level queries. Javadoc and learner comments are
  present, and there is no `var`.
- `docs/SPEC-R2.md` 6.4: rows 2 and 1 plus the new paragraph agree with the code and with each other
  under "the highest score that applies". `docs/walkthroughs/search.md` step 3 and the examples are accurate.
- `V8__user_id_indexes.sql`: valid MySQL. `(user_id, ended_at)` serves
  `findByUserIdAndEndedAtIsNull...` (equality on both) and `findByUserIdOrderByStartedAtDesc` and
  the delete (leading `user_id`). `(user_id, status)` serves `findByUserIdAndStatus` and
  `findByUserIdOrderByIdDesc`. No committed migration was edited (V8 is the only migration in the
  diff). `subscription-service/schema.sql` matches the live keys.
- `compose.yaml`: the key is only in auth-service and subscription-service, with `:-true`. The
  catalog and web containers do not have it (checked live). Both `application.properties` comments
  are accurate. The README row and the RUNBOOK Compose instructions are accurate, apart from
  finding 1. `make-env.sh`'s append check `grep -q "^${key}="` would handle the new key correctly
  (no false match with `GAMEFLIX_JOBS_INTERVAL_SECONDS`).
- KNOWN_LIMITATIONS, VERIFICATION, DECISION_LOG D-111..D-113 (all "Debra (on Claude (chat)'s
  recommendation)", Accepted), PROMPT_JOURNAL P-10 (prompt quoted, "What Debra changed" left for
  her), flow check `per-word search`, test counts (catalog 212, GameServiceTest 50).

## Fixes (Claude Code, after the review)
- **Blocker (make-env.sh writes GAMEFLIX_JOBS_ENABLED):** fixed. `make-env.sh` no longer writes it;
  `.env.example` keeps the line (run 28 requires every Compose variable there) with the reason; RUNBOOK says to remove a `false` from `.env`
  before `scripts/verify.sh`; README row, spec, acceptance checks (A-1), D-112 updated. Debra's
  `.env` never had the key, so no test run was affected.
- **Should-fix ("twice as fast"):** fixed. PERFORMANCE.md now says what the evidence shows (p99
  passes, growth no longer slows play) and what it does not (how much is the indexes alone);
  CHANGELOG, TD-28 and STATUS reworded.
- **Nits:** time 23:12 corrected; second-run evidence header rewritten with its commit; TEST_REPORT
  names commit `5bdcf8c`; lifecycle-job table scans added to TD-28; STATUS row 29 done and
  `work/done/` paths valid at close. Not done: the optional `"was was"` test (duplicate words are
  already harmless by construction, as the review notes).
- **Found while rerunning earlier acceptance scripts:** run 27 AC-5 and run 28 AC-2, AC-4 adjusted (assumptions.md A-2).
