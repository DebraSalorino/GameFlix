# Review: 33-catalog-page

Independent review of `git diff main..HEAD` on `run/33-catalog-page`. I read the diff and
checked the running stack (GET only) at http://localhost:8081.

## Verdict

**Approve after the should-fix items.** There are no blockers. The home and search modes are
correct. Failures in the new calls are caught. Every flow-checked piece of wording is still on
the page. The page has one `h1` and no inline styles or scripts. The stretched-link card keeps
`href="/games/N">Title<` intact, so `game_id()` still works. One real bug: "Jump back in" can
link to a game that is no longer available. There is also a spacing value that does not match
its own comment, and some small test gaps.

What I checked and found fine:
- **Page size 24.** `searchGames` has one caller, `CatalogPageController.home`. The admin pages
  use their own `/api/v1/admin/games` call. Catalog accepts `size` up to 48
  (`GameSearchParams`). The flow check does not depend on the old size of 12. `game_id()` and
  the admin "published game in the public catalog" check search by title. "home grid" (Lantern
  Moth Puzzleworks) is still on `/` (checked live).
- **Flow-checked wording.** `[0-9]+ games` ("94 games" live) and "Leaving soon" (card badge) are
  there. "Add to favorites" is there (grid cards pass `fav=true`). "No games matched", "Search:",
  "Clear filters" and the empty state's "Popular on GameFlix" are unchanged.
  `/?q=embr` → `href="/games/5">Ember Wastes Run<` (live). `src="/covers/` is there.
- **Home mode.** It is computed from the same blank checks as `activeFilters`, so `?q=` with an
  empty value is still home mode. Page 0 counts as home mode. On page 1 and above, `homeRows`
  and `listHistory` are never called (tested).
- **Clickability.** `.gf-card` is `position: relative`. `.gf-card-art` has no `position` or
  `transform`, so the stretched link's `::after` covers the whole article. `overflow: hidden`
  on the art does not clip it, because its containing block is outside the art.
  `.gf-card-fav` is `position: relative; z-index: 2`, which is above Bootstrap's `z-index: 1`,
  so the favorite button gets its own clicks.
- **44px targets.** Chips are `min-height: 44px`. The whole card is the title link's target.
  `.btn-sm` keeps `.btn`'s 44px. The hero button is 48px.
- **Contrast.** Dark `#0B0D12` on `#FFB547` (warn badges), `#0B0D12` on `#F2F4F8` (selected
  chip), `#F2F4F8` on `#0B0D12` (card badge and bar) and the muted labels on bg all pass 4.5:1
  by a wide margin.
- **Headings.** One `h1` (visually hidden in home mode), then `h2` for the hero and rows, then
  `h3` for the cards. In search mode the result line is the `h2`. Checked live: one `<h1`, no
  duplicate ids (`all-games` appears in two `th:if`/`th:unless` branches, so only one is
  rendered).
- **Code style.** No `var` and no streams in main or test code. Every new method has Javadoc.

## Findings

1. **should-fix — "Jump back in" links to games that have left the catalog.**
   `web-frontend/src/main/java/com/gameflix/web/CatalogPageController.java:248-257`.
   `PlayedGame` has `available` ("false once the game has left the catalog"). `history.html:14-23`
   handles this case: it shows no link and "No longer available". `addJumpBack` copies every
   entry into a `GameSummary`, so the card's stretched link goes to `/games/{id}`, and that
   answers "Game not found" for a hidden or archived game. Fix: `if (!played.available())
   { continue; }` before adding, with a learner comment. Add a controller test where a history
   entry has `available=false` and is not in the row.

2. **should-fix — Section spacing does not match its comment or the mockup.**
   `web-frontend/src/main/resources/static/css/gameflix.css:521-527`. The comment says "sections
   48px apart", but the value is `gap: 40px`. 40 is not on DESIGN.md's spacing scale
   (4, 8, 12, 16, 24, 32, 48), and the mockup uses `gap: 48px`. Fix: `gap: 48px`.

3. **should-fix — The hero's "Leaves MMM d" comes from the wrong source.**
   `web-frontend/src/main/resources/templates/index.html:24`. The spec says the hero shows
   "Leaves MMM d" "when `leavingOn`". The template looks the date up in `leavingNotes`, a map
   built from `rowLeaving` (`CatalogPageController.java:212-216`). It only works because D-120's
   featured game happens to be the first leaving-soon game. If Catalog's rule changes, or the
   rows list is missing, the date disappears silently, and the link between the two is hard to
   explain on camera. Fix: in `addHomeRows`, set a model attribute `featuredLeaves` from
   `featured.leavingOn()` (null when absent) and use it in the template. Add one assertion to
   `home_noFilter_showsHeroRowsAndAllGames` (EMBER has a `leavingOn`).

4. **should-fix (tests) — New failure paths are not tested.**
   `web-frontend/src/test/java/com/gameflix/web/CatalogHomeWebTest.java`. Three things are
   untested:
   (a) `listPlans` throws → 200 and the badges read "Tier N" (`planNames`, lines 287-302).
   (b) `currentSubscription` throws → "Details" (`planIncludes`).
   (c) `listHistory` throws → no "Jump back in", page still 200.
   Each is a few lines and proves the "extras never break the page" rule. There is also no test
   that `CatalogClient` sends `size=24`. A `MockRestServiceServer` check, or at least an
   assertion on the built URI, would protect AC "a paged grid of 24".

5. **nit — Hidden ordering dependency.**
   `CatalogPageController.java:222`. `addHomeRows` reads `model.getAttribute("showFavorites")`,
   which `addFavoriteModel` sets earlier in `home`. If someone moves the two calls, "Jump back
   in" silently disappears. Fix: pass `boolean profileSelected` into `addHomeRows` as a
   parameter. `home` can read it from the model once, or `addFavoriteModel` can return it.

6. **nit — Possible NPE on an empty history body.**
   `CatalogPageController.java:248`. `listHistory` returns `body(...)`, which is null for an
   empty body. Iterating null throws a `NullPointerException`, which is not a
   `RestClientException`, so the page would fail with a 500 error. `addHomeRows` already guards
   `rows` and uses `listOrEmpty` for this case. Do the same here.

7. **nit — The focus ring shows when the favorite button has focus.**
   `gameflix.css:726-730`. `.gf-card:focus-within .gf-card-art` also lifts the art and draws the
   ring when focus is on the favorite button, so it looks as if the card link is focused. Fix:
   `.gf-card:has(.gf-card-title:focus-visible) .gf-card-art`. Note that `:has` is supported in
   current browsers. Alternatively, keep `:focus-within` and document why.

8. **nit — The cover's alt text repeats the card title.**
   `fragments.html:101`, `index.html:35`. Each card reads "Mossback cover" and then the link
   "Mossback". With about 50 cards on `/`, screen-reader users hear every title twice. The image
   is not inside the link, so this is not an axe violation, and AC-3 requires the alt text.
   Optional follow-up: log a decision to use `alt=""` on the card art, because the title right
   next to it names it. Otherwise leave as is.

9. **nit — A misplaced comment.**
   `fragments.html:92`. The cover-card fragment was inserted between `<!-- The footer landmark.
   -->` and the `<footer>` it describes. That comment now sits above the cover-card comment.
   Move the fragment above line 92.

10. **nit — Chips drop the search.**
    `CatalogPageController.genreChips` / `filterUrl`. In search mode ("7 games for 'ember'"),
    clicking "Puzzle" drops `q`, while the Filter form next to it keeps `q` (hidden field). This
    matches the spec ("no `q`"), but the two controls behave differently. Mention it in
    assumptions.md or in the video so it is not taken for a bug.

11. **nit — Two `currentSubscription` calls.**
    A signed-in home request calls `currentSubscription` twice: `ServiceErrorHandler.graceEndsOn`
    and `planIncludes`. A signed-in home request now makes about 7 backend calls, as
    assumptions A-2 records. This is acceptable for the course; just be ready to explain it.

12. **nit — A plan badge can be empty.**
    `index.html:19`. If `featured.tierRequired` is outside 1-3, `heroPlan` is null and an empty
    bordered `span.gf-badge` is rendered. Fix: `th:if="${heroPlan != null}"`, as the card
    fragment already does.

13. **nit — One column of cards on a phone.**
    `gameflix.css:697`. `minmax(170px, 1fr)` is DESIGN.md's value. On a 375px phone it gives one
    column of cards about 340px wide by 450px tall, so the rows become very long. The screenshot
    set has no phone capture of `/`. Consider a phone media query with `minmax(140px, 1fr)` to
    get two columns, logged as a design decision, or at least add a phone screenshot as evidence.

## Fixes (Claude Code, after the review)
1. **Unavailable games in "Jump back in":** fixed; entries with `available=false` are skipped;
   test `home_unavailableHistoryGame_notInJumpBackIn`.
2. **Section gap:** 48px.
3. **Hero date from the row:** fixed; `featuredLeaving` is built from the featured game's own
   `leavingOn`.
4. **Failure tests:** added `home_historyFails_noJumpBackIn`, `home_plansFail_badgesSayTier`,
   `hero_subscriptionFails_offersDetails`; `size=24` is checked by a new flow check (a filter view
   shows exactly 24 cards).
- **Nits fixed:** a null history no longer fails the page; the card fragment now sits before the
  footer's comment. **Left:** Jump back in reads `showFavorites` (one profile check, documented);
  the lift also shows when the favorite button has focus (a visible cue, harmless); the alt text
  repeats the title (spec AC-3 fixes the alt text; DESIGN.md asks for it); chips drop `q` (as
  specified); the second current-subscription call comes from the grace banner (run 16) and is
  a separate concern; tiers outside 1 to 3 do not exist (SPEC); one column of cards at 375px
  (DESIGN.md's 170px minimum; phone screenshot in the run notes).
