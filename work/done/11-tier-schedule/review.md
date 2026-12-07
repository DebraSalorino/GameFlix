# Review: 11-tier-schedule

Reviewer: independent code review (Claude), 2026-12-07. Scope: `git diff main...HEAD` on
`run/11-tier-schedule` (33a7ded, b8a02d8) against spec.md AC-1..AC-6, idea.md, assumptions.md,
SPEC-R2 6.1 / 8.2, D-91, D-64, D-63, E-2, architecture.md, conventions.md.

What I ran: catalog-service `./mvnw -q -B test` (pass), web-frontend `./mvnw -q -B test` (pass),
`work/active/11-tier-schedule/acceptance.sh` (9 passed, 0 failed, 0 skipped), read-only SQL on the
project's Compose MySQL (8.0.46, time zone UTC), `GET :8082/api/v1/games/10`, `GET :8081/games/10`.

**No blockers.** Two should-fix, the rest nits.

## Checked and fine

- **V3 migration.** FK, index and CHECK are present in the live `SHOW CREATE TABLE`. MySQL
  8.0.46 enforces CHECK constraints (8.0.16 and later). The INSERT then DROP order is right. On a
  fresh volume the INSERT copies 0 rows and the seeder writes the entries.
- **Time zone.** The JDBC URL has `serverTimezone=UTC` and MySQL runs in UTC, so the
  `'2000-01-01 00:00:00'` literal and `UTC_TIMESTAMP(6)` are read back as UTC Instants. Live check:
  the DB row `2026-12-17 18:47:24.460301` comes back from the API as
  `"2026-12-17T18:47:24.460301Z"`. The license columns already relied on this mapping.
  `ddl-auto=validate` checks the entity against V3 on every stack start.
- **Hibernate.** All three EAGER collections are `Set`s, so there is no
  MultipleBagFetchException. A join fetch with a cartesian product is collapsed by the Sets.
  `findAllByOrderByReleaseDateDescIdAsc` now issues one more secondary select per game (the
  N+1 was already there for genres and regions). That cost is trivial with 12 games and is not a
  defect.
- **Boundary.** `effectiveFrom == now` counts as in effect (`!isAfter`) and is not counted as
  upcoming. Both are tested.
- **E-2.** Nothing outside `GameService` calls `getTierSchedule()`. Summaries, the filter, the
  detail and access-rules all go through `currentTierRank`. Subscription-service is unchanged: it
  reads `rules.tierRank()` on every play request and has no entitlement cache, so a scheduled
  change applies on the next request.
- **Test fixtures.** `GameServiceTest.game(...)` still yields the same tier at NOW, through one
  2000-01-01 entry. No existing assertion was removed or loosened, and the D-64 tests are
  untouched.
- **acceptance.sh edit.** The old `grep 'tierRank'` could never pass, because the contract's own
  `addTierEntry(int tierRank, ...)` matched it. The narrowed check is reasonable (see nit 6).
- **AC-4 evidence.** It runs v1.0-demo, then run 11 on the same volume (baseline, V2 and V3
  applied together), and diffs the tiers. The diff is identical and the column is dropped. This
  proves AC-4.
- **Accessibility.** The `dt`/`dd` pair is shown and hidden by the same condition, so the list
  stays well-formed.

## Findings

1. **should-fix: `currentTierRank` and `upcomingTierChange` are non-deterministic on ties.**
   `catalog-service/src/main/java/com/gameflix/catalog/GameService.java:197` and `:223`.
   - **What is wrong:** When two entries of a game have the same `effectiveFrom`, the winner is
     whichever one the `HashSet` iterates first. `TierScheduleEntry` has no equals/hashCode, so
     that order follows identity hash codes and can change between requests. V3 has no
     `UNIQUE (game_id, effective_from)` to prevent such a tie.
   - **Why it matters:** The same game could show tier 2 on one request and tier 3 on the next,
     and the access decision would flip with it. Run 20 (SPEC-R2 8.2: "add a future entry, edit…")
     makes such ties reachable through the admin pages. No test covers this.
   - **Fix:** Break ties by `createdAt`, then `id`, with a test. Alternatively, add the unique key
     in V3 now, which is cheaper than a V4 later and while V3 is unreleased.

2. **should-fix: the flow check can false-PASS a broken seed.**
   `scripts/flow-check.sh:221-226`.
   - **What is wrong:** The check passes if the Hollow Crown page says "Tier 2, included with
     Premium", meaning ten days have passed. It cannot tell that case from a seeder regression
     that makes the tier-2 entry take effect immediately, for example `now.minus(...)` or a
     missing tier-3 entry. Nothing else in `scripts/verify.sh` would catch that regression:
     `DataSeeder` has no unit test, and `acceptance.sh` (which does require
     `upcomingTierChange.tierRank = 2`) is not part of verify.
   - **Why it matters:** `verify.sh` is the single definition of done.
   - **Fix:** Decide which text to expect from the data instead of accepting either. For
     example, read the entry's `effective_from` with read-only SQL (the way `acceptance.sh`
     does) and require "Moves to Premium on <that date>" while it is in the future. Separately
     (nit), the expected text does not include the date, so a wrong date or time zone would
     still pass.

3. **nit: the seeded change happens at a time of day, but the page shows only a date.**
   `catalog-service/src/main/java/com/gameflix/catalog/DataSeeder.java:139`.
   - **What is wrong:** `now.plus(10 days)` keeps the wall-clock time; live it is
     2026-12-17T18:47Z. The page says "Moves to Premium on Dec 17, 2026", but for most of
     Dec 17 UTC the game is still tier 3. The idea.md and walkthrough example uses midnight.
   - **Fix:** `now.plus(...).truncatedTo(ChronoUnit.DAYS)` would make the shown date exact and
     match the walkthrough. This also helps the demo narration.

4. **nit: records overstate E-2.**
   - **What is wrong:** `docs/walkthroughs/tier-schedule.md` step 3 says `currentTierRank` is
     "the only place that reads tiers", and the `GameService` class Javadoc (line 29) still says
     "only currentTierRank reads the stored tier". `upcomingTierChange` also reads the schedule,
     which is allowed by the contract ("Everything else reads the tier only through
     currentTierRank").
   - **Why it matters:** Debra must explain this on camera.
   - **Fix:** Reword both to "only `GameService` reads the schedule; everything else asks
     `currentTierRank`".

5. **nit: the conventions are not fully applied.**
   - `TierScheduleEntry.java:45`: the `created_at` field has no explanatory comment, though every
     other field and annotation in the file has one.
   - `CatalogPageController.java:15-17`: `java.util.Locale` sits between the `java.time` imports
     instead of with the other `java.util` imports.

6. **nit: the acceptance and migration evidence are not reproducible or exact.**
   - `acceptance.sh:67`: `'private int tierRank|getTierRank'` would miss a reintroduced
     `private Integer tierRank` or a renamed field mapped to `tier_rank`. Adding `tier_rank` to
     the pattern closes that gap.
   - `docs/evidence/run-11-tier-schedule.txt`: the "after" table computes the current tier in
     SQL, not through `GameService`/the API. The migration script ("scratchpad r11-migrate.sh")
     is not in the repo, so Debra cannot re-run or show it.

7. **nit: the demo state depends on when the volume was seeded.**
   - **What is wrong:** A pre-run-11 volume makes `flow-check.sh` FAIL until
     `scripts/demo-reset.sh` is run. A volume older than ten days has no "Moves to" line.
   - **Status:** Both are documented (KNOWN_LIMITATIONS, assumption 5, D-91). They are mentioned
     only so Debra plans the recording: reset within ten days before recording.

Not reviewed as defects: docs/STATUS.md and the move of the run folder are still pending; per
RUN-PROTOCOL they happen at the end of the run.

## Resolution (by the builder, after the review)
1. Fixed in code: `GameService.newerSameMoment` breaks ties (later `createdAt`, then higher id),
   test `currentTierRank_sameMoment_newerEntryWins`. A unique key on (game_id, effective_from)
   was not added to V3: V3 has already run on this machine's database and Flyway would refuse an
   edited migration; run 20 (the admin schedule) can add it as a new migration if wanted.
2. Fixed: the flow check reads Hollow Crown's `upcomingTierChange` from Catalog and requires
   "Moves to Premium on <that date>" while it is ahead, "Tier 2, included with Premium" only when
   Catalog reports none. A seed regression is now caught by the new `DataSeederTest` (part of
   verify): Hollow Crown tier 3 now, tier 2 at 2026-12-17T00:00:00Z for a start on 2026-12-07.
3. Fixed: the seeded change is at midnight UTC.
4. Fixed: Javadoc and walkthrough say "only GameService reads the schedule".
5. Fixed: field comment; import order.
6. Fixed: the acceptance check also looks for `tier_rank`; the migration script is kept as
   `migrate-check.sh` in the run folder (pinned to commit 33a7ded). The "after" table is computed
   in SQL with the same rule as `currentTierRank`.
7. Documented (KNOWN_LIMITATIONS, STATUS "For Debra to check").
