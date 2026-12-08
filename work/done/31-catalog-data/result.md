# Result: 31-catalog-data

**Status:** done, 2026-12-08. D-115, D-120; D-122, D-123 (Claude Code, pending review).

**Built:** `catalog-service/src/main/resources/seed/games.json` (100 games, 11 genres; a copy of
`work/assets/games.json`); `DataSeeder` reads it into `SeedGame` records, validates every entry
(required values, tiers 1 to 3 including scheduled changes, known status, unique slug) before
saving, in one transaction; `GameSummaryResponse` gains `slug` and `leavingOn`;
`GET /api/v1/games/rows` (`GameService.rows`, `PlayHistoryService.popular(int)`), public, in the
OpenAPI file.

**Verify:** full `scripts/verify.sh` PASS (flow check 148 of 148: two checks added, one check's
page changed with its expect line unchanged, A-5); catalog tests 237; `acceptance.sh` 8 of 8;
after `scripts/demo-reset.sh`, 94 visible games and 12 newest (`docs/evidence/run-31-catalog-data.txt`).

**Review:** no blocker, 4 should-fix, 8 nits; all should-fix fixed (`review.md`).

**Known gaps:** covers are `/covers/<slug>.jpg`, served from run 32 (A-2); the featured game on a
fresh reset is Saltglass, not Ember Wastes Run (A-1, D-122: Debra to confirm).

**Other ideas (not built):** validate the seed file against the administrator form's rules; cache
the rows response.
