# Favorites

## Goal
Let a profile keep a list of favorite games (REQ-CAT-012, 013). SPEC-R2 section 6.2.

## Who it is for
A signed-in user with a selected profile.

## Behavior
With profile 40 selected and visible game 3:
- `PUT /api/v1/favorites/3` → 204. Again → 204, still one row.
- `GET /api/v1/favorites` → the summary fields of game 3 plus `"available":true`, newest first.
- `DELETE /api/v1/favorites/3` → 204; the list is empty.
- A game that later leaves the catalog stays in the list with `"available":false`.
- Failure cases: token without `profileId` → 409 `{"message":"Choose a profile first"}`;
  `PUT` for a hidden or unknown game → 404 `{"message":"Game not found"}`; no token → 401.
- Profile 41 of the same account has its own separate list.
- Pages: a favorite button on each catalog card and on the game page when a profile is
  selected; `GET /favorites` lists them, greying unavailable games with "No longer available".
  "Favorites" appears in the navigation.

## Out of scope
Play history and the library-delete endpoint (run 14).

## Constraints
Table `favorite` (profile_id, game_id composite key; user_id; created_at). Catalog reads the
caller through `CurrentUser` (E-1). The favorite button is a small form POST, no JavaScript.
`/favorites` uses the "needs a profile" check from run 10.

## Depends on
04-key-ids-and-service-token, 10-profiles-pages.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests: add twice keeps one row; remove; hidden game refused; unavailable game
   listed with `available` false.
3. A web-slice test proves 409 without `profileId` and 401 without a token.
4. A frontend test proves `/favorites` redirects to `/profiles` when no profile is selected.
5. `flow-check.sh` gains: favorite a game, see it on `/favorites`, remove it.
