# Catalog data: 100 games

## Goal
Grow the catalog to 100 games across 11 genres from a data file, and give the home page one
endpoint for its rows.

## Who it is for
Anyone browsing; Debra, who edits a data file instead of Java to change the catalog.

## Behavior
- Copy `work/assets/games.json` to `catalog-service/src/main/resources/seed/games.json`.
  `DataSeeder` reads it with Jackson when the `game` table is empty and creates the genres it
  finds (11: Action, Adventure, RPG, Strategy, Puzzle, Sports, Racing, Horror, Simulation,
  Platformer, Shooter), the games in file order, and each game's tier-schedule entries.
- Each entry has: title, slug, shortDescription, longDescription, publisher, developer,
  releaseDate, genres, tierRank, status, permittedRegions, licenseStartOffsetDays,
  licenseEndOffsetDays (both relative to first start-up), tierChange (`{"tierRank","inDays"}`
  or null), coverImage (`/covers/<slug>.jpg`), demoNote (ignored by the seeder).
- The first 12 entries are the release 2 games in their old order, so their ids and demo cases
  are unchanged: "Ember Wastes Run" leaves in 7 days; "Nebula Courier" starts in 30 days;
  "Frostline Siege Works" is DRAFT; "Clockwork Greenhouse" is US only; "Hollow Crown of Vael"
  drops to tier 2 in 10 days.
- New cases in the data: "Jetsam Kings" is ARCHIVED; "Inkfall" expired 30 days ago; "Vesper
  Atlas" and "Eidolon Post" are not yet licensed; "Dawnforge Trials" and "Kelpie Cup" are EU
  and UK only. 94 games are visible on day one.
- `publisher` now comes from the data (it was one fixed name).
- `GET /api/v1/games/rows` (public) → `{"featured": summary, "newest": [12], "leavingSoon":
  [up to 12, soonest first], "popular": [12]}`. `featured` is the visible leaving-soon game with
  the nearest end date, else the newest. `popular` uses the existing popular rule with 12.
  Summaries gain `slug` and `leavingOn` (a date or null).
- Failure case: a `games.json` entry naming a tier outside 1 to 3, an unknown status or a
  duplicate slug stops start-up with a message naming the entry.
- Paging: the catalog list accepts `size` up to 48 (default stays as it is).

## Out of scope
Cover image files and the fallback (run 32). Page layout (run 33). The `company` table (TD-04).

## Constraints
A Flyway migration is needed only if a column changes; adding genres and games is seed data,
not a migration. An existing volume keeps its 12 games until `scripts/demo-reset.sh` runs: say
so in `STATUS.md` and the README. Tests and flow checks that assert counts tied to the old 12
games may have their expected numbers updated to the new data, proving the same rule; list
each such change in `assumptions.md`.

## Depends on
30-design-foundation.

## Done when
1. `scripts/verify.sh` passes after `scripts/demo-reset.sh`.
2. A test loads the real `games.json` and proves: 100 entries, unique slugs, the first 12
   titles in the old order, 11 genres.
3. `DataSeeder` tests: seeds from a small fixture; does nothing when games exist; each failure
   case above stops with a clear message.
4. `GameServiceTest`: `rows` returns the four lists with the right ordering and limits, and
   never includes a hidden game.
5. After a reset, `GET /api/v1/games?size=48` reports 94 visible games in total (evidence).
6. `flow-check.sh` still passes; any expected number that changed is listed in
   `assumptions.md` with the reason.
