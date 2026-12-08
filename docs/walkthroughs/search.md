# Walkthrough: typo-tolerant search (run 12)

SPEC-R2 6.4; REQ-CAT-015 to 017; D-36, D-70. `GET /api/v1/games?q=embr` (the catalog page
`/?q=embr` calls it).

| Step | File · method | What happens |
|---|---|---|
| 1 | `GameController` → `GameService.searchGames` | Paging defaults; every game, newest release first. |
| 2 | `isVisible`, `matchesFilters` | Hidden games and those failing the genre, tier or region filter are dropped first. |
| 3 | `searchScore(title, q)` | Lower-case, trim. 4: title starts with the query; 3: contains it; otherwise each query word (`words`) gets its own level from `wordLevel`: 2 if it starts a title word, else 1 if it is within `allowedTypos` (0 / 1 / 2 by length) of a title word by `editDistance`, else 0; any word at 0 gives 0, otherwise the score is the lowest word level (D-113, run 29). |
| 4 | `searchGames` | Score 0 dropped; `List.sort` by score, high first, keeping newest release first within a score. |
| 5 | `searchGames` | The page is cut after ordering; `totalElements` counts the matches. |
| 6 | `editDistance(a, b)` | Levenshtein with two rows: each cell is the cheapest of delete, insert, or replace (0 when the letters match). |

"Ember Wastes Run": `ember` 4, `wastes` 3, `was ru` 2, `embr` 1, `embr was` 1 (run 29), `wastelnd` 0 ("wastes" is 3
edits away, 8 letters allow 2), `xyz` 0. Tests: `GameServiceTest` (search section).

A result that follows the rules but can surprise: `run` lists "Rune Ledger Tactics" (starts
with "run", 4) before "Ember Wastes Run" (contains it, 3) (KNOWN_LIMITATIONS). Until run 29,
`embr was` found nothing, because each level needed every word to pass the same test; since D-113
each word is matched on its own.
