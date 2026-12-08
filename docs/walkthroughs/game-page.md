# Walkthrough: the game page (run 35; DESIGN.md "Page layouts: Game page")

`GET /games/{id}` → `CatalogPageController.gameDetail` → `game.html`.

## 1. What stayed
The game from Catalog (404 page for a hidden game), the plans, the viewer state (`signedOut`,
`noPlan`, `noAccess`, `included`, `upgrade`) and every sentence the flow check reads: "This game
needs the Premium plan or higher.", "You do not have a plan yet.", "Included in your plan",
"Upgrade to Ultimate to play", the tier-change line and "Tier N, included with {plan}".

## 2. What run 35 adds (`addGamePageExtras`)
- **Your access** (signed in only): `subscriptionClient.accessCheck(token, gameId)` (run 34's
  `GET /api/v1/access-check`) → one `AccessRow` per condition with a label (`accessLabel`). If the
  call fails, `accessUnavailable` shows "Access details are unavailable right now." and the rest
  of the page is unchanged.
- **Sessions line:** for an included game, the SESSIONS detail "1 of 2 in use" becomes "1 of 2"
  (`sessionCounts`); the page writes "Playing as {profile}. 1 of 2 sessions in use."
- **Leaving:** Catalog's detail now carries `leavingOn` (run 35, `GameService.getVisibleGame`
  uses run 31's `leavingOn`): the badge "Leaving Dec 21" and the notice "Leaves GameFlix on
  December 21, 2026."
- **Breadcrumb** (Browse / first genre / title), the release date as "March 14, 2024", the plan
  badge from `planNamesFrom(plans)` (shared with the catalog page), and the wide art when present.
- **More like this:** `searchGames(null, firstGenre, …)`, the first 6 games that are not this one,
  shown with run 33's `cover-card` fragment. A failure leaves the row out.

## 3. The checklist's markup
Each `li` holds an SVG icon (`aria-hidden="true"`: decoration), then a `visually-hidden` "Passed"
or "Not met", the label and the detail. Colour (`--gf-ok`, `--gf-danger`) is never the only signal.

## Tests
`GamePageWebTest` (11), `GameServiceTest` (detail `leavingOn`), flow checks "game page checklist
heading" and "game page checklist plan line", `work/done/35-game-page/acceptance.sh`, axe on two
game pages.
