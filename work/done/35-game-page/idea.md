# Game page

## Goal
Rebuild `/games/{id}` as in the approved mockup (`docs/design/reference/game.dc.html`), with the
"Your access" checklist.

## Who it is for
Anyone deciding whether to play a game.

## Behavior
- Layout from DESIGN.md: breadcrumb (Browse / first genre / title); key art (wide art when the
  game has it, otherwise the portrait cover beside the details); badges (plan name; "Leaving
  {date}" when leaving soon); title; meta line (genres, release year, publisher).
- The action panel keeps the four existing viewer states and their existing wording:
  visitor (register call to action), signed in with no plan (choose a plan), included in the
  plan (Play form button and favorite button), needs upgrade (the upgrade message and a link
  to the upgrade page). Under "included", one line: "Playing as {profile}. {n} of {limit}
  sessions in use."
- Notices: "Leaves GameFlix on {date}." when leaving soon; "Moves to {plan} on {date}" when a
  tier change is scheduled (existing text).
- "About this game": long description and a details list (Publisher, Developer, Released,
  Genres, Available in, Plan).
- "Your access" (signed-in users only): the five conditions from
  `GET /api/v1/access-check`, each with a check or cross icon that has a text alternative
  ("Passed", "Not met"), a label (Subscription, Plan, Availability, Region, Sessions) and the
  detail line.
- "More like this": up to 6 visible games sharing a genre, as cover cards.
- Example: a Premium subscriber on "Ember Wastes Run" sees five passed checks and a Play
  button. An Essential subscriber sees "Plan: Essential does not include Premium games" marked
  not met, and the upgrade action.
- Failure cases: if the access-check call fails, the page still renders without the panel and
  with a one-line notice "Access details are unavailable right now."; a hidden game is the
  existing 404 page.

## Out of scope
The play page itself (run 36). Trailers, ratings, reviews.

## Constraints
DESIGN.md rules. "More like this" uses the existing list endpoint with the game's first genre
(no new Catalog endpoint). At most four service calls for the page.

## Depends on
33-catalog-page, 34-access-explain.

## Done when
1. `scripts/verify.sh` passes with the existing game-page flow checks unchanged.
2. Controller tests: each of the four viewer states still produces its wording; the checklist
   is present for a signed-in user and absent for a visitor.
3. A test proves the page renders with the notice when the access-check client throws.
4. A rendering test proves each checklist icon has its text alternative.
5. `flow-check.sh` gains: the game page for a Premium user contains "Your access" and
   "Premium covers this game".
6. Screenshot of `/games/5` saved under `docs/evidence/screens/35-game-page/`; axe scan of
   `/games/1` clean if Node is available.
