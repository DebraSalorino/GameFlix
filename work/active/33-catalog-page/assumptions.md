# Assumptions: 33-catalog-page

- **A-1 (hero game):** the idea's example hero is Ember Wastes Run; the rule (D-120: the first
  leaving-soon game) gives Saltglass on a fresh reset (D-122, pending Debra's review). The rule is
  kept.
- **A-2 (service calls):** the idea allows "at most three service calls (rows, the grid page, and
  history when signed in)". The page also calls genres, plans (for the badge names), favorites,
  and, for a signed-in user with a featured game, the current subscription ("Play now"). Read as
  "three calls for the new content"; history is asked only with a selected profile.
- **A-3 (history note):** DESIGN.md's example says "Played yesterday"; the spec uses
  "Played Dec 8" (a date, no relative wording). Kept the date.
- **A-4 ("1 games"):** the existing wording "N games" is kept (a flow-checked pattern), also for 1.
- **A-5 (search box):** the "Search titles" field is gone from the page: the top bar's search
  (run 30) does the same; a search keeps its `q` through the filter form's hidden field.
- **A-6 (one hero link):** the spec's single action link; the mockup's favorite button in the
  hero is left out (the grid card has it).
- **A-7 (stretched link):** "the whole card is one link" uses Bootstrap's `stretched-link` on the
  title anchor, so the anchor's text stays exactly the title (flow-check's `game_id` reads
  `href="/games/N">Title<`). The hover lift uses margins, not `transform` (a transform would
  shrink the clickable area to the art).
- **A-8 (th:block):** Thymeleaf runs `th:replace` before `th:each` on one element, so each loop is
  a `th:block` around the card.
