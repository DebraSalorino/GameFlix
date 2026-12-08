# Walkthrough: the catalog page (run 33; DESIGN.md "Page layouts: Catalog")

`GET /` → `CatalogPageController.home` → `index.html`.

## 1. Two views
- **Home view** (no `q`, `genre`, `tier`, `region`, first page): hero, genre chips with the
  availability and region form, rows, then "All games" (a grid of 24 with paging).
- **Search or filter view:** the visible h1 "Game catalog", the chips and form, a result line
  ("2 games for 'ember'"), the grid and paging; the empty state is unchanged (REQ-CAT-019).

## 2. What the controller asks for
1. `catalogClient.searchGames(...)`: the grid page (`size=24`, `CatalogClient.SEARCH_PAGE_SIZE`).
2. `catalogClient.listGenres()`: the chips (`genreChips` builds "All" plus one `GenreChip` per
   genre; each link keeps `tier` and `region`; the selected one has `aria-current="true"`).
3. `planNames(token)`: tier → plan name for the badges ("Tier N" when the plans cannot be read).
4. `addFavoriteModel`: the favorite buttons, only with a selected profile.
5. Home view only, in `addHomeRows`: `catalogClient.homeRows()` (`GET /api/v1/games/rows`, run
   31) → `featured`, `rowNewest`, `rowLeaving`, `rowPopular`; `addJumpBack` reads the profile's
   history (only with a selected profile) into `rowJumpBack`, turned into `GameSummary` records so
   one card fragment shows every row; `planIncludes` asks for the current subscription to choose
   "Play now" over "Details". Each of these is an extra: a failure is logged and the row left out.

## 3. The cover card (`fragments :: cover-card(game, planName, note, warn, fav)`)
A 3:4 cover (`game.coverUrl()`, run 32) with the plan badge and a "Leaving soon" badge, the title
bar, the genre and an optional note ("Leaves Dec 21" in the warning colour, or "Played Dec 5").
The title link has Bootstrap's `stretched-link`: its `::after` box covers the whole `article`
(which is `position: relative`), so the whole card is one link while the link's text stays the
title. The favorite form sits above that box (`z-index: 2`). On hover or focus the art lifts 4px
with a 2px focus ring; the lift uses margins, because a `transform` would make the art, not the
card, the link's box (A-7). In `index.html` each loop is a `th:block` around the card, because
Thymeleaf runs `th:replace` before `th:each` on the same element (A-8).

## Tests
`CatalogHomeWebTest` (views, rows, Jump back in, chips, hero link), `CoverCardWebTest`,
`CatalogTemplateFilesTest`; flow checks "home row New on GameFlix", "home row Last chance to
play", "home grid heading All games", "home hero", "a search shows no hero";
`work/done/33-catalog-page/acceptance.sh`.

## Try it
http://localhost:8081/, then a chip, then a search from the top bar; sign in with a profile and
play a game to see "Jump back in".
