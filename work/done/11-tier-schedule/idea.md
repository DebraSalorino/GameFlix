# Tier schedule

## Goal
Derive a game's current tier from a schedule, so tiers can change over time (REQ-CAT-003,
022). SPEC-R2 section 6.1.

## Who it is for
Subscribers (an older game becomes available on a cheaper plan) and the access decision.

## Behavior
- Migration: create `tier_schedule` (id, game_id, tier_rank, effective_from, created_at);
  insert one row per game from `game.tier_rank` with `effective_from` 2000-01-01; drop
  `game.tier_rank`.
- Current tier = the entry with the latest `effective_from` not after now. Example: entries
  (tier 3, 2000-01-01) and (tier 2, 2026-12-17). On 2026-12-16 the tier is 3; on 2026-12-17
  it is 2.
- Only `GameService.currentTierRank(game, now)` changes (E-2). Summaries, the tier filter and
  `access-rules` all show the current tier.
- `GET /api/v1/games/{id}` adds `upcomingTierChange`: `{"tierRank":2,"effectiveFrom":"2026-12-17T00:00:00Z"}`
  or null.
- Edge case: a game with no entry in effect is not visible and its access-rules are 404.
- Seed: every seeded game gets one entry; one tier-3 game also gets a tier-2 entry 10 days
  after startup.
- The game page shows "Moves to Premium on Dec 17, 2026" when set.

## Out of scope
Administrator endpoints for the schedule (run 20).

## Constraints
The entity no longer has a `tierRank` field. `DataSeeder` writes schedule rows. Existing
tests that set a tier are updated to set a schedule entry, without weakening what they prove.

## Depends on
02-flyway.

## Done when
1. `scripts/verify.sh` passes.
2. `GameServiceTest` covers: one entry; a future entry not yet in effect; the moment it takes
   effect; no effective entry → hidden.
3. A test proves `upcomingTierChange` is null with no future entry and filled with one.
4. After migrating a `v1.0-demo` volume, every game's current tier equals its old `tier_rank`
   (evidence saved).
5. The tier filter test from D-64 (`tier=2` shows tier 1 and 2) still passes.
6. `flow-check.sh` still passes, including the tier-3 upgrade message.
