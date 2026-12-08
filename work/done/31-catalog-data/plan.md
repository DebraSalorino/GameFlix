# Plan: 31-catalog-data

1. Acceptance tests (subagent). Commit.
2. `seed/games.json`; `DataSeeder` reads it (records `SeedGame`, `SeedTierChange`, `validate`).
3. `GameSummaryResponse` + `slug`, `leavingOn`; `GameService.toSummary`; `GameRowsResponse`;
   `GameService.rows`; `PlayHistoryService.popular(int)`; `GameController` `/games/rows`;
   `SecurityConfig` permitAll; `docs/api/catalog.openapi.json`.
4. Quick verify, commit. `scripts/demo-reset.sh`; evidence; flow checks for rows and 94; full
   verify; review; records (README and STATUS: reset needed for the 100 games); merge.
