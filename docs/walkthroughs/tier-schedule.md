# Walkthrough: tier schedule (run 11)

SPEC-R2 6.1; REQ-CAT-003, 022; rule E-2; D-91.

| Step | File · method | What happens |
|---|---|---|
| 1 | `V3__tier_schedule.sql` | Creates `tier_schedule`, copies every game's `tier_rank` into an entry effective 2000-01-01, drops the column. |
| 2 | `Game.tierSchedule` / `TierScheduleEntry` | A game loads its entries with it (EAGER). `addTierEntry` adds one. |
| 3 | `GameService.currentTierRank(game, now)` | The entry with the latest `effectiveFrom` not after `now` (a tie: the one made later); null if none. Only `GameService` reads the schedule (E-2); summaries, the tier filter (`tier=2` → tiers 1 and 2, D-64), the detail and access-rules all call it. |
| 4 | `GameService.isVisible` | Also needs a tier in effect; `getAccessRules` answers 404 without one. |
| 5 | `GameService.upcomingTierChange` | The earliest entry after `now` → `GameDetailResponse.upcomingTierChange` (`{"tierRank","effectiveFrom"}` or null). |
| 6 | web `CatalogPageController.gameDetail` | When set: plan name for the new tier + date in UTC → "Moves to Premium on Dec 17, 2026" on `game.html`. |

Example: entries (3, 2000-01-01) and (2, 2026-12-17). On 2026-12-16 the game is tier 3 and shows
the "Moves to" line; from 2026-12-17T00:00:00Z it is tier 2 everywhere (Subscription's access
decision reads it through access-rules). Tests: `GameServiceTest`, `GameDetailJsonTest`,
`GamePageTierChangeWebTest`.
