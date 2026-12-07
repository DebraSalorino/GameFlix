# Result: 11-tier-schedule

**Status:** done · SPEC-R2 6.1, 8.2; REQ-CAT-003, 022; E-2; D-91

## What was built
- Catalog: V3 `tier_schedule` (every game's old tier kept, column dropped); `TierScheduleEntry`;
  `GameService.currentTierRank` from the schedule (ties: the newer entry; none → hidden, access-rules
  404) and `upcomingTierChange` in the game detail. Seed: Hollow Crown of Vael moves to tier 2 at
  midnight UTC ten days after the first start.
- Web: "Moves to Premium on Dec 17, 2026" on the game page.
- Evidence: a v1.0-demo volume migrated with every tier unchanged (`docs/evidence/run-11-tier-schedule.txt`).
- Tests: 292 → 312. Flow checks: 80.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 80 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 9 passed, 0 failed, 0 skipped`.

## For Debra
- Run `scripts/demo-reset.sh` once (and within ten days before recording) to see the "Moves to" line.

## Known gaps
- No unique key on (game_id, effective_from) (ties are resolved in code); editing the schedule is run 20.
