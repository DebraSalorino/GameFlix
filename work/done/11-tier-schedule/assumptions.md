# Assumptions: 11-tier-schedule

1. **The seeded future entry is on "Hollow Crown of Vael"** (tier 3 → 2, ten days after the first
   start): the flow check's tier-3 messages use Starfall Cartographers, which stays tier 3. (D-91)
2. **The seed's tier entries start 2000-01-01T00:00:00Z**, like the migration's.
3. **`currentTierRank` returns `Integer`** (null = no tier in effect, so the game is hidden and its
   access-rules are 404), as the contract says.
4. **"Moves to {plan} on {date}"**: the plan is the cheapest plan reaching the new tier; the date
   is formatted in UTC as "Dec 17, 2026".
5. **Existing volumes**: V3 keeps every tier (evidence), but the seeded future entry only exists on
   a volume seeded by run 11's code; `scripts/demo-reset.sh` was run once here. The flow check
   accepts both "Moves to Premium on …" and, after ten days, "Tier 2, included with Premium".
6. **Acceptance script fix**: its "Game.java has no tierRank" check also matched the contract's
   own `addTierEntry(int tierRank, ...)` parameter; it now looks for the field or getter only.
7. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance
   1 of 6 before the code).
