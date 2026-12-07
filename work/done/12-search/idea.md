# Search

## Goal
Make catalog search typo-tolerant with prefix matching, ordered by relevance (REQ-CAT-015 to
017). SPEC-R2 section 6.4.

## Who it is for
Anyone searching the catalog.

## Behavior
Lower-case the query and titles; split into words on anything not a letter or digit. Each
visible game gets the highest score that applies; score 0 is dropped; order by score, then
newest release. With the seeded title "Ember Wastes Run":

| Query | Score | Why |
|---|---|---|
| `ember` | 4 | The title starts with the query |
| `wastes` | 3 | The title contains the query |
| `was ru` | 2 | Every query word starts a title word |
| `embr` | 1 | 4 letters, edit distance 1 from "ember" |
| `wastelnd` | 0 | 8 letters allow distance 2, but "wastes" is 3 away |
| `xyz` | 0 | No match: the page shows the no-results state |

Allowed edit distance per query word: 0 for 1 to 3 letters, 1 for 4 to 7, 2 for 8 or more.
A blank `q` keeps today's order (newest release first). Genre, tier and region filters apply
before scoring. Paging applies after ordering.

## Out of scope
A search engine, MySQL full-text search, any new library (D-70). Popular titles (run 14).

## Constraints
Stays in Java inside `GameService` (D-36 stands). Edit distance is one small commented method
(standard Levenshtein). The response shape of `GET /api/v1/games` does not change.

## Depends on
01-safety-net.

## Done when
1. `scripts/verify.sh` passes.
2. `GameServiceTest` has one test per row of the table above.
3. A test proves a score-4 game is listed before a score-1 game for the same query.
4. A test proves a blank `q` returns newest release first.
5. A test of the edit-distance method: ("ember","embr") = 1, ("kitten","sitting") = 3,
   ("", "abc") = 3.
6. `flow-check.sh` gains: searching `embr` shows "Ember Wastes Run".
