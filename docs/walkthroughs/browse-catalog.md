# Walkthrough: browse, search and view a game (M-03)

Requests traced through `catalog-service`. SPEC: docs/SPEC.md section 6. (The web pages that
call these endpoints are traced in `docs/walkthroughs/catalog-pages.md`, phase 4.)

## `GET /api/v1/games?q=tactics&tier=2`

| Step | File · method | What happens | SPEC |
|---|---|---|---|
| 1 | `SecurityConfig.securityFilterChain` | `GET /api/v1/games` is `permitAll()`: no token needed. (A token that *is* sent must be valid, or the filter answers 401.) | section 6 |
| 2 | `dto/GameSearchParams` + `@Valid @ModelAttribute` | Spring copies `q`, `genre`, `tier`, `region`, `page`, `size` into the record by name and checks: tier 1 to 3, region US/EU/UK, page ≥ 0, size 1 to 48, short text. `tier=abc` or `tier=7` → `BindException`. | sections 4, 6 |
| 3 | `GlobalExceptionHandler.handleValidation` | (only on a broken rule) 400 `{"message":"Invalid input","errors":{"tier":"..."}}`. | section 4 |
| 4 | `GameController.searchGames` | Calls the service; Spring writes the record as JSON with status 200. | M-03 |
| 5 | `GameService.searchGames` | Reads the clock once (`now`); fills defaults page 0, size 12. | section 6 |
| 6 | `GameRepository.findAllByOrderByReleaseDateDescIdAsc` | Loads every game, newest release first (genres and regions come along: `FetchType.EAGER`). | section 6 |
| 7 | `GameService.isVisible` | Rule 1: keeps a game only if `status == PUBLISHED` and `licenseStart <= now < licenseEnd`. | rule 1 |
| 8 | `GameService.matchesFilters` | Rule 3: title contains `q` ignoring case (blank `q` = no filter); has a genre with that name; **available at the tier**: `currentTierRank(game, now) <= tier`, so `tier=2` keeps tier 1 and tier 2 games and drops tier 3 (D-64, replacing D-35); region in `permittedRegions`. | rule 3, E-2 |
| 9 | `GameService.searchGames` (paging) | Cuts out `[page*size, page*size+size)`; computes `totalElements` and `totalPages` (rounded up). | section 6 |
| 10 | `GameService.toSummary` / `isLeavingSoon` | Builds `GameSummaryResponse`; `leavingSoon` is true when visible and `licenseEnd <= now + 14 days`. | rule 2 |

Result: `{"content":[...],"page":0,"size":12,"totalElements":1,"totalPages":1}`.

## `GET /api/v1/games/{gameId}`
`GameController.getGame` → `GameService.getVisibleGame`: loads by id (`findGame`; missing →
`GameNotFoundException`), then a hidden game (draft, not started, ended) also throws
`GameNotFoundException`, so the public cannot tell "hidden" from "missing". →
`GlobalExceptionHandler.handleGameNotFound` → 404 `{"message":"Game not found"}`. A visible game
returns `GameDetailResponse` (summary fields plus long description, publisher, developer,
release date, permitted regions).

## `GET /api/v1/games/{gameId}/access-rules` (used by Subscription, M-05)
Needs a valid token: `SecurityConfig` → `anyRequest().authenticated()`; the `JwtDecoder` checks
HS256 signature, `exp` and `iss` with the shared `JWT_SECRET`, without calling Auth.
`GameService.getAccessRules` loads the game (missing → `GameNotFoundException`), then refuses any
game whose status is not PUBLISHED with the same `GameNotFoundException` → 404
`{"message":"Game not found"}` (D-63), so a DRAFT or ARCHIVED game can never be played. A
PUBLISHED game gets its rules **whether or not it is inside its licensing window**, so
Subscription can still answer LICENSE_EXPIRED: `tierRank` (from `currentTierRank`, rule E-2),
`licenseStart`, `licenseEnd`, `permittedRegions`.

## `GET /api/v1/genres`
`GameService.listGenreNames` → `GenreRepository.findAllByOrderByNameAsc` → names A to Z.

## Seed data (`DataSeeder.run`, M-07; run 31, D-115)
Runs at startup; does nothing if `game` already has rows. Reads `seed/games.json` with Jackson
into `SeedGame` records, checks every entry (`validate`: required values, tier 1 to 3, a known
status, unique slugs) before saving anything, then saves the 11 genres in order of first
appearance and the 100 games in file order (`toGame`: licence dates are days from the first
start; a `tierChange` becomes a second tier entry at midnight UTC). The first 12 entries are the
release 2 games in their old order: "Ember Wastes Run" ends 7 days after first start (leaving
soon); "Nebula Courier" starts 30 days after first start (hidden); "Frostline Siege Works" is
DRAFT; "Clockwork Greenhouse" is US only. 94 games are visible on day one.

## Home page rows (`GET /api/v1/games/rows`; run 31, D-120)
`GameController.rows` → `GameService.rows(playHistoryService.popular(12))`: the visible games
newest first; `newest` is the first 12; `leavingSoon` the leaving-soon games sorted by licence
end (stable sort, so ties stay newest first), at most 12; `featured` the first leaving-soon
game, else the newest. Every summary now also has `slug` and `leavingOn` (`GameService.leavingOn`).
Tests: `GameServiceTest` (rows section), `GameRowsSecurityTest`, `DataSeederTest`, `SeedFileTest`.

Evidence: `docs/evidence/phase-2.txt`, `docs/evidence/prompt-02.txt` (D-63, D-64). Tests: `GameServiceTest` (10, including `draftGame_hasNoAccessRules`, `publishedGameOutsideLicenseWindow_stillHasAccessRules`, `tierFilter_returnsGamesAvailableAtThatTier`), `AdminPathSecurityTest` (E-7).
