# Spec: 35-game-page

Traces to `idea.md` (Behavior; Done when 1 to 6), DESIGN.md "Page layouts: Game page", "Panel",
"Access checklist", "Cover card"; run 34 (`GET /api/v1/access-check`).

## Contract
| Part | Shape |
|---|---|
| Catalog | `GameDetailResponse` gains `LocalDate leavingOn` (appended; the same rule as the summaries: the UTC date the licence ends when the game is leaving soon, else null). OpenAPI note only (schemas are not in the contract file). |
| Web DTOs | `GameDetail` gains `LocalDate leavingOn` (appended). New `AccessCheck(Long gameId, boolean allowed, String reasonCode, List<AccessCheckCondition> conditions)` and `AccessCheckCondition(String key, boolean passed, String detail)`. |
| Client | `SubscriptionClient.accessCheck(String token, Long gameId)` → `GET /api/v1/access-check?gameId=`. |
| Controller | `gameDetail` keeps every existing model attribute and the five viewer states. New: `accessCheck` (null for a visitor, and null when the call fails, then `accessUnavailable=true`), `accessRows`: a list of `AccessRow(String label, boolean passed, String detail)` with labels Subscription, Plan, Availability, Region, Sessions (from the keys); `sessionCounts` ("1 of 2": the SESSIONS detail with " in use" removed; null unless the viewer state is `included` and the check answered); the page writes "Playing as {currentProfile.name}. {sessionCounts} sessions in use." (without "Playing as …" when no profile is selected); `leavingText` ("Leaves GameFlix on December 21, 2026." when `leavingOn`, else null); `badgeLeaving` ("Leaving Dec 21" or null); `breadcrumbGenre` (first genre or null); `moreLikeThis` (up to 6 games from `catalogClient.searchGames(null, firstGenre, null, null, null)` without this game; empty without a genre or when the call fails); `planNames` as on the catalog page. |
| Page | `game.html` after the mockup: a breadcrumb `nav` (aria-label "Breadcrumb": Browse → `/`, the first genre → `/?genre=…`, the title with `aria-current="page"`); key art (`CoverResolver.wide` when present, else the cover beside the text); badges (`badgeLeaving` in the warning colour, plan name); the title as the page's one `h1`; a meta line (genres, release year, publisher). The action panel (`.gf-panel`, aria-label "How to play") with the five existing states and all their existing wording; under "included" the Play form, the sessions line, and the favorite form. Notices: `leavingText`; `tierChangeText` (existing). "About this game" (`h2`): long description and a `dl`: Publisher, Developer, Released ("March 14, 2024"), Genres, Available in (codes joined by ", "), Plan (existing text "Tier N, included with {plan}"). "Your access" (`h2`, signed in only, when `accessRows` is not empty): an `ul.gf-access-list`, one `li` per row with an icon (`aria-hidden` SVG) followed by a `visually-hidden` "Passed" or "Not met", the label and the detail. When `accessUnavailable`: one notice line "Access details are unavailable right now." "More like this" (`h2`) with cover cards (`fragments :: cover-card`) when not empty. |
| CSS | Sections "Game page" and "Access checklist" in `gameflix.css`; no inline styles; no JavaScript. |

## Acceptance criteria
- **AC-1** `scripts/verify.sh` passes; existing game-page flow checks unchanged.
- **AC-2** Controller tests: signed out → "This game needs the Premium plan or higher." and "Register", no "Your access", `accessCheck` never called; no plan → "You do not have a plan yet."; included → "Included in your plan", the Play form, "Your access" with five rows, and "Playing as Debra. 1 of 2 sessions in use."; upgrade → "Upgrade to Ultimate to play" and "See the plans"; no access → "Your plan does not give access right now.".
- **AC-3** `accessCheck` throws → 200, "Access details are unavailable right now.", no "Your access" list, the action panel still shown.
- **AC-4** Rendering test: each checklist `li` contains `visually-hidden` "Passed" or "Not met" matching `passed`, the label and the detail; Essential on a Premium game shows "Essential does not include Premium games" with "Not met".
- **AC-5** "More like this": shows up to 6 games of the first genre without the game itself; absent when the search fails.
- **AC-6** Catalog test: `GameDetailResponse.leavingOn` is the licence end date for a leaving game and null otherwise; the page shows "Leaves GameFlix on December 21, 2026.".
- **AC-7** Flow check: the Premium user's `/games/$EMBER_ID` contains "Your access" and "Premium covers this game".
- **AC-8** Screenshot `docs/evidence/screens/35-game-page/` (game page signed out, from `scripts/screenshots.sh`); axe gate clean on `/games/1` and `/games/$EMBER_ID` signed out.
- **AC-9** One `<h1` on the game page; no `style=` and no `<script` in `game.html`.
