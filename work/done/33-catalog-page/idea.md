# Catalog page

## Goal
Rebuild `/` as the catalog page in the approved mockup (`docs/design/reference/catalog.dc.html`,
DESIGN.md "Page layouts").

## Who it is for
Visitors and signed-in users browsing for something to play.

## Behavior
- One Thymeleaf fragment, `cover-card`, renders a game everywhere it is listed: cover (through
  `CoverResolver`), plan badge by name (Essential, Premium, Ultimate), title bar, genre, optional
  note, and the existing favorite form button when a profile is selected.
- With no search and no filter, `/` shows, in order: the hero (the `featured` game from
  `GET /api/v1/games/rows`: badges, title, meta line, short description, "Play now" for a
  signed-in user whose plan includes it, otherwise "Details"); genre chips and the
  availability select; rows "Jump back in" (only with a selected profile and some history),
  "New on GameFlix", "Last chance to play" (note "Leaves Dec 21" in the warning colour),
  "Popular on GameFlix"; then "All games", a paged grid of 24.
- With a search or any filter: a result line ("7 games for 'ember'"), the chips, the grid, and
  paging. The no-results state keeps its existing text, the active filters, "Clear filters" and
  the popular titles.
- Chips are links that set `genre`; the selected one is filled. "All" clears the genre.
- Example: signed out on a fresh reset, the hero is "Ember Wastes Run" with a "Leaving" badge,
  and "Last chance to play" starts with the game whose licence ends soonest.
- Failure cases: Catalog unreachable → the existing 503 error page; a profile with no history
  simply has no "Jump back in" row; a game with no cover file shows its generated cover.

## Out of scope
The game page (run 35). Changing search, filter or paging rules. Infinite scroll or carousels.

## Constraints
DESIGN.md rules. Keep the query parameters (`q`, `genre`, `tier`, `region`, `page`) and every
piece of wording the flow check asserts. The home page makes at most three service calls
(rows, the grid page, and history when signed in).

## Depends on
32-cover-art.

## Done when
1. `scripts/verify.sh` passes with all existing catalog flow checks unchanged.
2. Controller tests: no filter → model has featured and the row lists; with `q` → no hero and
   no rows; signed in with history → "Jump back in" present; without → absent.
3. A rendering test proves the `cover-card` fragment outputs the title, plan name, `alt` text
   and a link to `/games/{id}`.
4. A test proves the selected genre chip is marked with `aria-current="true"`.
5. `flow-check.sh` gains: the home page contains "New on GameFlix", "Last chance to play" and
   "All games"; `/?q=embr` shows "Ember Wastes Run" and no hero.
6. `scripts/screenshots.sh` output for `/` is saved under `docs/evidence/screens/33-catalog-page/`.
7. If Node is available, the axe scan of `/` is clean of critical and serious violations.
