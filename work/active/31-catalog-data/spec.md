# Spec: 31-catalog-data

Traces to `idea.md` (Behavior, Done when 1 to 6); D-115, D-120.

## Contract
| Part | Shape |
|---|---|
| Data file | `catalog-service/src/main/resources/seed/games.json`, a copy of `work/assets/games.json` (100 entries). |
| Seeder | `DataSeeder(GameRepository, GenreRepository, Clock)` (Spring) reads `classpath:seed/games.json`; package-private `DataSeeder(GameRepository, GenreRepository, Clock, Resource seedFile)` reads any file (tests). When `gameRepository.count() > 0` it does nothing and does not read the file. Otherwise it parses the file with Jackson into records (`SeedGame`, `SeedTierChange`), validates every entry first, then saves one `Genre` per distinct genre name in order of first appearance, then the games in file order with: slug, title, short and long description, publisher, developer, releaseDate, status, permitted regions, licence start = now + `licenseStartOffsetDays` days, licence end = now + `licenseEndOffsetDays` days, `coverImage` as given, the current tier from 2000-01-01 and, when `tierChange` is not null, a tier entry `tierChange.tierRank` from midnight UTC `tierChange.inDays` days after now. `demoNote` is read and ignored. |
| Validation | Start-up stops (`IllegalStateException`) before anything is saved, with a message naming the entry's position (1-based) and title, when an entry has `tierRank` outside 1 to 3, an unknown `status` (not a `GameStatus` name), or a `slug` already used by an earlier entry (the message also says "duplicate slug"). A file that cannot be read or parsed also stops start-up with a message naming the file. |
| Summaries | `GameSummaryResponse` gains `slug` (String) and `leavingOn` (`LocalDate`, the licence end's UTC date when `leavingSoon` is true, else null), as its last two components. |
| Rows | `GET /api/v1/games/rows`, public → `GameRowsResponse(featured, newest, leavingSoon, popular)`. `GameService.rows(List<GameSummaryResponse> popular)`: visible games only; `newest` = first 12 by release date descending then id ascending; `leavingSoon` = visible leaving-soon games sorted by licence end ascending (ties keep newest release first), at most 12; `featured` = first of `leavingSoon`, else first of `newest`, else null; `popular` = the list given. `GameController` passes `PlayHistoryService.popular(12)`; `popular()` keeps returning 4 (it calls `popular(4)`). Added to `docs/api/catalog.openapi.json` and the security `permitAll` list. |
| Paging | `size` already accepts 1 to 48 (unchanged). |

## Acceptance criteria
- **AC-1** `scripts/verify.sh` passes after `scripts/demo-reset.sh`.
- **AC-2** `SeedFileTest` loads the real `seed/games.json`: 100 entries; slugs unique; the first 12 titles are, in order, Lantern Moth Puzzleworks, Velocity Pebble Rally, Clockwork Greenhouse, Quiet Harbor Lights, Ember Wastes Run, Iron Tideline Tactics, Pitchside Legends 2049, Frostline Siege Works, Starfall Cartographers, Hollow Crown of Vael, Rune Ledger Tactics, Nebula Courier; exactly 11 distinct genres (the eleven names in idea.md); every entry passes the seeder's validation.
- **AC-3** `DataSeederTest` (new tests; the existing one stays): a 3-entry fixture is seeded with the right genres, publisher, offsets, regions, status and tier change; nothing is read or saved when games exist; tier 4, status "LIVE" and a repeated slug each stop with a message naming the entry (and nothing is saved).
- **AC-4** `GameServiceTest`: `rows` returns `newest` (max 12, newest first), `leavingSoon` (max 12, soonest end first), `featured` (the soonest leaving, or the newest when none is leaving), `popular` as passed; no hidden game (DRAFT, ARCHIVED, not yet licensed, expired) appears in `newest`, `leavingSoon` or `featured`; summaries carry `slug` and `leavingOn`.
- **AC-5** After a reset, `GET /api/v1/games?size=48` reports `totalElements` 94 (evidence `docs/evidence/run-31-catalog-data.txt`), and `GET /api/v1/games/rows` answers 200 with 12 newest.
- **AC-6** `flow-check.sh` passes; any changed expected value is listed in `assumptions.md`; added checks: the rows endpoint answers with a featured game, and `GET /api/v1/games?size=48` reports 94.
- **AC-7** The contract test passes with `/api/v1/games/rows` in `docs/api/catalog.openapi.json`; a security test proves `/api/v1/games/rows` is public.
