# Access-rules cache and entitlement overrides

## Goal
Cache each game's access rules for up to 60 seconds so play survives a brief Catalog outage
(REQ-ENT-025 to 027), and let an override grant one user one game (REQ-ADM-021). SPEC-R2
sections 7.7 and 7.8.

## Who it is for
Players (fewer failed play requests) and support staff (overrides, created in run 21).

## Behavior
Cache, inside `CatalogClient`, timed with the `Clock`:
- First play of game 3 at 12:00:00 calls Catalog. A play at 12:00:30 uses the cached rules and
  does not call Catalog. A play at 12:01:01 calls Catalog again.
- Catalog down at 12:00:30 → the cached rules are used and play is granted. Catalog down with
  no fresh entry → 503 `{"message":"GameFlix cannot check access right now. Please try again."}`
  and no session.
- A 404 from Catalog is not cached.
- `gameflix.entitlement.cache-seconds` (default 60); 0 turns the cache off.

Override (table `entitlement_override`: user_id, game_id, reason, expires_at, created_by):
- User 12 has no subscription and an unexpired override for game 9 (tier 3): play is granted;
  the session limit used is 1.
- The same user on game 4 (no override) → NO_SUBSCRIPTION.
- The override expired a second ago → NO_SUBSCRIPTION.
- An override does not beat the licensing window or the region: game 9 not permitted in the
  user's region → REGION_BLOCKED.
- The heartbeat honours the override the same way.

## Out of scope
Creating overrides (run 21 adds the administrator endpoint; tests here insert rows through
the repository). Blocking overrides (D-74). Caching whole decisions (D-75).

## Constraints
An in-memory map; no new dependency. One more private method in `EntitlementService` (E-3).
Record in `KNOWN_LIMITATIONS.md` that a tier or licensing change can take up to 60 seconds to
reach the decision. Update TD-08.

## Depends on
18-sessions-and-heartbeat.

## Done when
1. `scripts/verify.sh` passes.
2. `CatalogClient` tests with a fixed `Clock`: fresh entry used; expired entry refetched;
   outage with a fresh entry served; outage with none is the unreachable error; 404 not
   cached; cache-seconds 0 always calls.
3. `EntitlementServiceTest`: one test per override bullet above.
4. `flow-check.sh` gains: play a game, stop `catalog-service`, play the same game again
   within 60 seconds (granted), then start the service again.
