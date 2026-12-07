# Play history, popular titles, profile library

## Goal
Record what each profile has played (REQ-CAT-007, 008), show popular titles when a search
finds nothing (REQ-CAT-019), and delete a profile's library when the profile is deleted
(REQ-ACC-035). SPEC-R2 sections 6.3 and 6.5.

## Who it is for
Signed-in users; Auth and Subscription as callers.

## Behavior
- `POST /api/v1/play-history` `{"gameId":3}` with profile 40 → 204. First call creates the row
  with `play_count` 1; the second makes it 2 and updates `last_played_at`.
- `GET /api/v1/play-history` → `[{"gameId":3,"title":"...","coverImage":"...",
  "lastPlayedAt":"...","playCount":2,"available":true}]`, newest first. A game past its
  `license_end` stays with `available` false.
- `GET /api/v1/games/popular` (public) → up to 4 visible games by total `play_count`, then
  newest release. With no history at all it returns the 4 newest visible games.
- `DELETE /api/v1/profiles/41/library` with account 12's token → 204; deletes favorites and
  history where `user_id` = 12 and `profile_id` = 41. Another account's token deletes nothing
  (still 204).
- Auth's profile delete now calls that endpoint first, forwarding the user's token and the
  correlation headers. Catalog unreachable → Auth answers 503 and the profile is not deleted.
- Pages: `GET /history`; the no-results state on `/` gains "Popular on GameFlix".
- Failure cases: no `profileId` → 409 `{"message":"Choose a profile first"}`.

## Out of scope
Subscription calling `POST /play-history` after a session starts (run 18).

## Constraints
Table `play_history` (profile_id, game_id composite key; user_id; first_played_at;
last_played_at; play_count). Auth gets a small `CatalogClient` (base URL `CATALOG_BASE_URL`,
2-second connect and 5-second read timeouts). No `depends_on` from Auth to Catalog in Compose.

## Depends on
13-favorites.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests in Catalog: first play, repeat play, unavailable game kept, popular ordering,
   popular fallback with no history.
3. A test proves the library delete only removes rows of the token's own user.
4. Mockito tests in Auth: profile delete calls Catalog first; Catalog failure leaves the
   profile in place and returns 503.
5. A frontend test proves the no-results page includes the popular titles.
6. `flow-check.sh` gains: `/history` renders; a search for `xyz` shows "Popular on GameFlix".
