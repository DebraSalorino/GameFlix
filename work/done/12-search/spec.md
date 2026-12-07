# Spec: 12-search

SPEC-R2 6.4; REQ-CAT-015 to 017; D-36, D-70. Every criterion traces to `idea.md`. All in
`catalog-service`, class `GameService` (no new class, no library).

## Contract (names the tests use)

| Member of `GameService` | Shape |
|---|---|
| `int searchScore(String title, String query)` (package-private) | Lower-cases both (`Locale.ROOT`) and trims the query. 4 when the title starts with the whole query; else 3 when it contains it; else 2 when every query word starts some title word; else 1 when every query word is within its allowed edit distance of some title word; else 0. Words: split on any run of characters that are not a letter or digit (`[^\p{L}\p{N}]+`), empty pieces ignored. Allowed distance per query word: 0 for 1–3 letters, 1 for 4–7, 2 for 8 or more. A query with no words scores 0. |
| `static int editDistance(String a, String b)` (package-private) | Standard Levenshtein distance (insert, delete, substitute each cost 1). |
| `searchGames(GameSearchParams)` | Unchanged response shape. Blank `q`: visible games passing the filters, newest release first (as today). Non-blank `q`: visible games passing the genre, tier and region filters, scored; score 0 dropped; ordered by score (high first), then newest release first, then id; paging after ordering; `totalElements` counts the matches. |

## Acceptance criteria (with "Ember Wastes Run")
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | `ember` → 4; `wastes` → 3; `was ru` → 2; `embr` → 1; `wastelnd` → 0; `xyz` → 0 (and `searchGames` returns no games for `xyz`). | Behavior table; Done 2 |
| AC-2 | For one query, a score-4 game is listed before a score-1 game, whatever their release dates. | Done 3 |
| AC-3 | A blank `q` returns newest release first. | Done 4 |
| AC-4 | `editDistance("ember","embr")` = 1, `("kitten","sitting")` = 3, `("","abc")` = 3. | Done 5 |
| AC-5 | Filters apply before scoring; paging after ordering. | Behavior |
| AC-6 | `flow-check.sh`: searching `embr` shows "Ember Wastes Run"; `scripts/verify.sh` passes. | Done 1, 6 |
