# Review: 31-catalog-data

Independent review of `git diff main...run/31-catalog-data` (commits bbea781..4d383ae) against
`idea.md`, `spec.md`, `assumptions.md` and `docs/conventions.md`. Reviewer did not build or
reset the stack.

## What was checked and holds

- `cd catalog-service && ./mvnw -B -q test`: exit 0, 235 tests (README still says 212, see 9).
- `work/active/31-catalog-data/acceptance.sh` against the running stack: 8 passed, 0 failed.
- `catalog-service/src/main/resources/seed/games.json` is byte-identical to
  `work/assets/games.json` (`cmp`). 100 entries, every entry has all 16 keys, 100 unique slugs,
  11 genres, tiers 38/42/20.
- First 12 entries against `main`'s Java seeder: same titles in the same order (so game ids 1 to
  12 are unchanged; `/games/1` in `scripts/screenshots.sh` and the a11y gate is still Lantern
  Moth Puzzleworks), same short descriptions, developers, release dates, tiers, statuses,
  genres, regions (Clockwork Greenhouse US only), licence windows (-365/+1095 days = old
  `longAgo`/`farAhead`; Ember Wastes Run +7; Nebula Courier starts +30), same publisher
  ("GameFlix Sample Publishing"), Frostline Siege Works DRAFT, Hollow Crown of Vael tier 3 with a
  tier-2 change at midnight UTC 10 days out (same `truncatedTo(DAYS)` expression as before).
- Changed fields of the old 12: `longDescription` (was short description + "This is a sample
  game invented ..."; now its own prose) and `coverImage` (was `https://placehold.co/...`, now
  `/covers/<slug>.jpg`). No test, flow check or template asserts either value for a seeded game
  (tests that mention placehold.co build their own fixtures). Cover paths 404 on 8081 until run
  32 (A-2; confirmed `curl /covers/mossback.jpg` → 404, home page itself 200).
- Genre ids changed (old: Action=1 ... Sports=6; new: order of first appearance, Puzzle=1,
  Sports=2, Action=3 ...). Nothing uses genre ids: the frontend and flow check filter by name and
  `/api/v1/genres` sorts by name. No action needed.
- Seeder order: count check before reading, read, `validate` over all entries, then genres in
  first-appearance order, then games in file order, `saveAll`. Publisher from data. Unreadable or
  missing file → `IllegalStateException` naming the file (`readSeedFile`, catches `IOException`
  from `getInputStream` and Jackson 3's unchecked `JacksonException`).
- Jackson 3.1.5 behaviour, tried with a plain `JsonMapper.builder().build()` as the seeder uses:
  an unknown property (e.g. an extra `"notes"` key) is **ignored**, so an extra field does not
  break start-up; `demoNote` being a component is harmless. A missing or null `int` (tierRank,
  offsets, `tierChange.inDays`) fails parsing (`FAIL_ON_NULL_FOR_PRIMITIVES` is on), and a bad
  `releaseDate` fails parsing; both stop start-up through `readSeedFile` with the file name and
  Jackson's 0-based reference chain (`Object[][1]->...["releaseDate"]`). `"tierRank":"2"` is
  coerced to 2. `[]` parses to an empty list.
- `GameService.rows`: visible only (via `isVisible`), newest = repository order (release desc,
  id asc) capped at 12, leaving soon filtered then stable-sorted by licence end (ties keep newest
  first) capped at 12, featured = first leaving, else first newest, else null. `leavingOn` is the
  UTC date only when `isLeavingSoon`. `popular(int)` keeps `popular()` at 4.
- `GET /api/v1/games/rows`: literal mapping beats `/games/{gameId}` (proved by
  `GameRowsSecurityTest` asserting 200 with body, A-4); `SecurityConfig` permitAll and OpenAPI
  entry added; `ApiContractTest` passes.
- Consumers of the two new summary fields: web-frontend `GameSummary` (7 components) is read by
  Spring Boot's mapper, which ignores unknown properties; live home page renders 200 with the
  new data. Subscription service only reads `/games/{id}/access-rules`, unaffected.
- `flow-check.sh`: all 135 of `main`'s `expect_*` lines are still present (acceptance AC-6). No
  expected value changed. Seeded game ids are looked up by title. "home grid" (Lantern Moth 7th
  newest; at most 10th once Vesper Atlas, Eidolon Post and Nebula Courier start, all released
  later) and "genre+region filter" (Quiet Harbor Lights 5th of 18) stay on page 1. The admin
  check creates a game and archives it in the same function, so the 94 check holds on a second
  run without a reset (unless that check fails between Publish and Archive, which leaves a 95th
  visible game; acceptable).

## Findings

1. **should-fix** `scripts/flow-check.sh:184-185` and `docs/evidence/run-31-catalog-data.txt`:
   the new check `"totalElements":94` is only true for the first 4 days after a reset.
   Saltglass's licence ends at +4 days (→ 93), Ember Wastes Run at +7 (→ 92), Vesper Atlas
   starts at +14, Eidolon Post at +21, Nebula Courier at +30. The old flow check's only clock
   dependency was Ember Wastes Run's 7-day window; this tightens it to 4 days, so a flow check (or
   `verify.sh`) run on day 5 after a reset fails with nothing broken. It also fails on any volume
   seeded before run 31 (12 games), which is intended but should be said.
   Fix (pick one): (a) keep 94 but rename the check "94 visible games (within 4 days of
   scripts/demo-reset.sh)" and say in the comment and STATUS that a reset is required before
   recording and before `verify.sh` once 4 days have passed; or (b) assert a range that holds for
   the whole demo window, e.g. `expect_match ... '"totalElements":(9[0-4])'`, keeping the exact 94
   in the evidence file only. (a) is simpler to explain; (b) is more robust. Record the choice in
   `assumptions.md`.

2. **should-fix** `catalog-service/src/main/java/com/gameflix/catalog/DataSeeder.java:175-193`
   (`validate`): several bad entries pass validation and then fail with an unhelpful error, some
   of them **after the genres are already saved**:
   - `genres` null or missing (e.g. misspelled key, which Jackson 3 silently ignores) →
     `NullPointerException` at line 131, no entry named.
   - `permittedRegions` null → NPE in `new HashSet<>(null)` at line 228, no entry named.
   - `slug`, `title`, `releaseDate`, descriptions, publisher, developer or `coverImage` null →
     passes `validate`, then the database rejects `saveAll` (NOT NULL columns).
   - `tierChange.tierRank` outside 1..3 (e.g. 4) → passes `validate`, then the database CHECK
     `ck_tier_schedule_rank` rejects `saveAll`.
   In the last two cases the genres were saved one by one in their own transactions before
   `saveAll` failed. On the next start `gameRepository.count()` is 0, the seeder saves the genres
   again and fails on `uk_genre_name`, so the service cannot start until
   `scripts/demo-reset.sh`. This breaks the spec's "validates every entry first ... before
   anything is saved" promise for these cases.
   Fix: in `validate`, after the status check, add (each with the same `name` prefix):
   `if (entry.tierChange() != null && (entry.tierChange().tierRank() < 1 || entry.tierChange().tierRank() > 3))`
   → "tierChange.tierRank must be 1, 2 or 3"; and one check that `title`, `slug`, `releaseDate`,
   `genres` (non-empty) and `permittedRegions` (non-empty) are not null, message "missing
   <field>". Add one `DataSeederTest` case for a tier-change rank of 4 and one for missing
   `genres`. Optionally also put `@Transactional` on `run` (one line, explained) so any later
   database failure rolls back the genres too.

3. **should-fix** `docs/SPEC-R2.md:76` ("Seed data stays in each `DataSeeder` (Java)") and
   `docs/SPEC-R2.md:556` ("one tier-3 game also gets a future entry dropping it to tier 2 in 10
   days") now disagree with the build: the data is in JSON and three games have a tier change
   (Hollow Crown of Vael, Rustline 2→1 in 5 days, Cinder Crown 3→2 in 10 days). D-115 (accepted)
   covers the JSON move; the extra tier changes come from the data Claude (chat) wrote. CLAUDE.md
   says SPEC-R2 wins over other documents, so leave SPEC-R2 alone but add a short note to the
   run's records: a line in `assumptions.md` (A-6) and a DECISION_LOG entry "Proposed by Claude
   Code, Pending review" saying D-115 supersedes SPEC-R2 3.1 line 76 and that section 10's "one
   tier-3 game" is a minimum, with Rustline and Cinder Crown as extra examples. Alternatively ask
   Debra to amend SPEC-R2.

4. **should-fix** (records, plan step 4 not done yet) documents that still describe the 12-game
   seed or placehold.co images:
   - `README.md:151`: catalog test count 212 → 235.
   - `README.md` and `docs/STATUS.md` (around lines 15-25 / "Before recording"): say that an
     existing volume keeps its 12 games until `scripts/demo-reset.sh` runs, and that the new 94
     flow check fails on an old volume (idea.md Constraints requires this).
   - `catalog-service/README.md:43-45`: "6 genres and 12 sample games ... Hollow Crown" → 11
     genres, 100 games from `seed/games.json`, the tier changes.
   - `docs/walkthroughs/browse-catalog.md:44-48` ("Saves 6 genres and 12 invented games") →
     describe reading the JSON file and `validate`; add a row for `GET /api/v1/games/rows`
     (`GameController.rows` → `PlayHistoryService.popular(12)` → `GameService.rows`) and the two
     new summary fields near line 19.
   - `docs/walkthroughs/stack-and-pipeline.md:13`: "6 genres and 12 games" → 11 and 100.
   - `scripts/demo-reset.sh:5` comment: "12 games" → "100 games".
   - `docs/RUNBOOK.md:45`: "(12 games, 3 plans, ...)" → 100 games.
   - `docs/KNOWN_LIMITATIONS.md:39` "Fine for 12 games." → fine for 100 games (load-checked in
     run 27 only at 12); `:31` and `:42` say images come from placehold.co: now they are local
     `/covers/` paths that show empty boxes until run 32 (A-2).
   - `docs/PERFORMANCE.md:67` ("holds only 12 games") and `docs/TECH_DEBT.md` TD-05: note the
     catalog is now 100 games (cost per request grows; the p95 numbers were measured on 12).
   - `docs/VERIFICATION.md:16` (DataSeeder row): its suggestion "Read the sample games from a JSON
     file" is now done; point at `DataSeederTest`/`SeedFileTest` and suggest a new change.
   - `CHANGELOG.md`: one line for 100 games/11 genres and one for `GET /api/v1/games/rows`.
   - Historical text (`docs/SPEC.md:44, 186`, `CHANGELOG.md:59`, `docs/STATUS.md:65`, D-23, work/done/*)
     describes release 1 and should stay as written.

5. **nit** `scripts/flow-check.sh:176-180` (A-5): moving "leaving soon badge" from `/` to
   `/?q=ember+wastes` is acceptable under idea.md's Constraints (same rule, same expected text, no
   expected value changed) and is not a weakening of the rule tested; it does stop proving that
   the unfiltered home page shows a leaving-soon game. Run 33 adds the "Last chance to play" row
   on `/`; note in `result.md` that run 33 should add a check for that row on `/`. The comment
   points at `work/done/31-catalog-data/assumptions.md`, which only exists after the folder moves;
   fine if the move happens at merge.

6. **nit** `DataSeeder.java:98-103`: the `SeedGame` record's Javadoc documents only `demoNote`;
   conventions ask for a Javadoc block per class. Add `@param` lines for at least
   `licenseStartOffsetDays`, `licenseEndOffsetDays`, `tierChange` and `coverImage`, and say in one
   line that Jackson 3 ignores keys the record does not name (so a misspelled key is silently
   dropped; see 2). `SeedTierChange` likewise lacks `@param`s.

7. **nit** `DataSeeder.java:180` vs Jackson parse errors: validation messages count entries from
   1, Jackson's parse errors (missing int, bad date) show a 0-based index (`Object[][4]`). Mention
   in the `readSeedFile` Javadoc that Jackson counts from 0, so Debra can explain it on camera.

8. **nit** An empty `games.json` (`[]`) seeds nothing, logs "Seeded 0 genres and 0 games", and
   starts with an empty catalog; every restart reads the file again. Acceptable; optionally make
   `validate` reject an empty list ("games.json has no entries").

9. **nit** `GameController.java:35` `HOME_ROW_SIZE = 12` duplicates `GameService.java:48`
   `ROW_SIZE = 12`. Make `GameService.ROW_SIZE` package-private and use it in the controller, or
   leave both with a comment that they must match.

10. **nit** `GameService.java:9` and `GameController.java:7` import `GameRowsResponse` out of
    alphabetical order, and `GameService.java:15-16` put `ZoneOffset` before `LocalDate`. Reorder.

11. **nit** `GameService.java:542`: `leaving.sort((first, second) -> ...)` is fine and not a stream
    chain; `leaving.sort(Comparator.comparing(Game::getLicenseEnd))` reads more plainly, with a one-
    line comment on the method reference. Optional.

12. **nit** A-1/D-122 (featured is Saltglass, not Ember Wastes Run): rule followed correctly.
    Note for Debra: Saltglass leaves 4 days after a reset, so the hero changes to Ember Wastes
    Run on day 4 and the evidence file's "featured: Saltglass" is only reproducible within that
    window; another reason to reset right before recording (ties to finding 1).

## Verdict

No blocker. Merge after 1, 2 and 4 (records); 3 can be a pending decision entry. The seed data,
first-12 compatibility, rows endpoint, security and contract changes are correct.

## Fixes (Claude Code, after the review)
1. **Time-bound 94 check:** fixed; the flow check accepts 85 to 99 visible games and says why
   (A-7). The evidence file still records 94 right after the reset.
2. **Validation gaps:** fixed. `validate` also requires title, slug and releaseDate, at least one
   genre and one region, and a `tierChange.tierRank` of 1 to 3; `run` is `@Transactional`, so a
   save failure leaves no genres behind. Two tests added (no genres, tier change to 5).
3. **SPEC-R2 3.1 and 10:** notes added in SPEC-R2; D-123; A-6.
4. **Records:** README test count (237), catalog README, `browse-catalog.md` (seed and a rows
   section), `stack-and-pipeline.md`, `demo-reset.sh` comment, RUNBOOK, KNOWN_LIMITATIONS
   (covers row, "Fine for 100 games", placehold.co row removed), PERFORMANCE, TD-05,
   VERIFICATION, CHANGELOG, STATUS (reset note).
- **Nits:** record `@param` Javadoc added; the row size is one constant (`GameService.ROW_SIZE`,
  used by the controller). Left: Jackson's own parse errors count entries from 0 (its message,
  not ours); an empty `[]` file seeds nothing (allowed); import order and `Comparator.comparing`
  (style only); the evidence's featured game is Saltglass only in the first 4 days (dated in the
  file). Run 33 adds a "Leaving" check on `/` itself.
