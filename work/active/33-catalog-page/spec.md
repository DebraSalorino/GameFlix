# Spec: 33-catalog-page

Traces to `idea.md` (Behavior; Done when 1 to 7), DESIGN.md "Cover card", "Row", "Hero",
"Chips", "Page layouts: Catalog"; D-114, D-120, D-122.

## Contract
| Part | Shape |
|---|---|
| Web DTOs | `GameSummary` gains `LocalDate leavingOn` (appended after `slug`). New `dto/GameRows(GameSummary featured, List<GameSummary> newest, List<GameSummary> leavingSoon, List<GameSummary> popular)`. |
| CatalogClient | `searchGames` asks for `size=24`. New `GameRows homeRows()` → `GET /api/v1/games/rows` (public). |
| Home mode | `GET /` with no `q`, `genre`, `tier`, `region` and no `page` (or page 0): model `homeMode=true`, `featured`, `rowNewest`, `rowLeaving`, `rowPopular` (each a list, empty when missing), `rowJumpBack` (the selected profile's history, at most 12, most recent first; empty when signed out, without a profile, or when the call fails). A failing rows call leaves the hero and rows out; the page still renders the grid. Any filter or `page>0`: `homeMode=false`, none of those attributes are filled (`featured` null, lists empty) and `homeRows`/`listHistory` are not called. |
| Plan names | Model `planNames`: a map from tier rank to plan name from `subscriptionClient.listPlans(token)`; on failure each badge says `Tier N`. |
| Hero | When `featured` is not null: a `section.gf-hero` with badges (plan name; "Leaving" in the warning colour when `leavingSoon`), the title as an `h2`, a meta line (genres joined by ", ", then "Leaves MMM d" when `leavingOn`), the short description, and one primary link: **"Play now"** to `/games/{id}` when the signed-in user's current subscription `hasAccess` and its `tierRank` ≥ the game's tier, otherwise **"Details"** to `/games/{id}`. The picture is `CoverResolver.wide(...)` when present, else the cover. |
| Cover card | Fragment `fragments :: cover-card(game, planName, note, warn, fav)` in `fragments.html`: an `article.gf-card` holding the cover `<img>` (alt "<title> cover"), the plan badge (text), a "Leaving soon" badge when the game is leaving soon, the title as `<a href="/games/{id}" class="gf-card-title stretched-link">Title</a>` (the stretched link makes the whole card one link; the title anchor's content is exactly the title), the genre (first genre) in muted text, the optional note (class `gf-note-warn` when `warn`), and when `fav` and `showFavorites` the existing favorite form, placed above the stretched link. History cards pass a played game adapted to the same fields (no plan badge, note "Played <MMM d>"). |
| Rows | `section.gf-row` with an `h2` (26px) and a grid `repeat(auto-fill, minmax(170px, 1fr))`, in this order: "Jump back in" (only when `rowJumpBack` is not empty), "New on GameFlix", "Last chance to play" (each card's note "Leaves MMM d", warning colour), "Popular on GameFlix" (only when not empty). Empty rows are not shown. |
| Chips | `nav.gf-chips` (aria-label "Genres"): "All" then one link per genre; each link sets `genre` and keeps `tier` and `region` (no `q`, no `page`); the selected one (or "All" when no genre) has `aria-current="true"` and is filled. Next to them a GET form with the Availability select (and Region), keeping `q` and `genre` as hidden fields, and a "Filter" button. |
| All games | Heading "All games" (home mode) with the count "N games" under it; in search/filter mode a result line `N games for 'q'` when `q` is set, else `N games`. The grid uses the cover-card fragment with `fav=true`. Paging and the no-results state (text, active filters, "Clear filters", popular titles) unchanged. |
| Headings | One `h1` "Game catalog" (visually hidden in home mode, visible otherwise). |
| CSS | `gameflix.css` sections "Cover card", "Rows", "Hero", "Chips"; covers 3:4 with a 10px radius; hover/focus lifts 4px with a 2px `--gf-focus` ring. No inline styles, no JavaScript. |

## Acceptance criteria
- **AC-1** `scripts/verify.sh` passes; every existing `expect_*` line in `scripts/flow-check.sh` is unchanged.
- **AC-2** Controller tests: home mode → model has `featured` and the three row lists, and `homeRows` called once; `?q=ember` → `featured` null, `homeRows` and `listHistory` never called, no `gf-hero` in the HTML; signed in with a profile and history → "Jump back in" in the HTML; signed in without history → no "Jump back in"; `homeRows` throws → 200 with the grid and no hero.
- **AC-3** Rendering test of the cover card: title, plan name ("Premium" for tier 2), `alt="<title> cover"`, `href="/games/{id}"` with exactly the title as link text, "Leaving soon" for a leaving game, note in `gf-note-warn`.
- **AC-4** Chips test: with `genre=Puzzle` the Puzzle chip has `aria-current="true"` and "All" does not; with no genre "All" has it; chip links keep `tier`.
- **AC-5** Hero test: signed out → "Details", not "Play now"; signed in with an including plan → "Play now".
- **AC-6** Flow check gains: `/` contains "New on GameFlix", "Last chance to play" and "All games"; `/?q=embr` shows "Ember Wastes Run" and no `gf-hero`.
- **AC-7** Screenshots of `/` in `docs/evidence/screens/33-catalog-page/`; axe gate clean on `/`, `/?q=ember`, `/?genre=Puzzle` (`docs/evidence/a11y/33-catalog-page/`).
- **AC-8** No `style=` attribute and no `<script` in `index.html` and the cover-card fragment; the home page HTML has exactly one `<h1`.
