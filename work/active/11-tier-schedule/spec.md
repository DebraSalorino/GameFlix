# Spec: 11-tier-schedule

SPEC-R2 6.1 (and 8.2 game page row); REQ-CAT-003, 022; rule E-2. Every criterion traces to
`idea.md`. Catalog code in `catalog-service`, package `com.gameflix.catalog`; page in `web-frontend`.

## Contract (names the tests use)

| Type | Shape |
|---|---|
| Migration `V3__tier_schedule.sql` (catalog) | Table `tier_schedule`: `id` BIGINT AUTO_INCREMENT PK, `game_id` BIGINT NOT NULL (FK `game.id`, index), `tier_rank` INT NOT NULL (CHECK 1–3), `effective_from` DATETIME(6) NOT NULL, `created_at` DATETIME(6) NOT NULL. Inserts one row per game (`tier_rank` from `game.tier_rank`, `effective_from` `2000-01-01 00:00:00`, `created_at` now), then drops `game.tier_rank`. |
| `TierScheduleEntry` (`@Entity`, table `tier_schedule`) | `@ManyToOne` `game` (column `game_id`); constructor `TierScheduleEntry(Game game, int tierRank, Instant effectiveFrom, Instant createdAt)`; getters `getId`, `getGame`, `getTierRank`, `getEffectiveFrom`, `getCreatedAt`. |
| `Game` | no `tierRank` field or getter any more; constructor loses the `int tierRank` parameter (the other 13 stay in order). `@OneToMany(mappedBy = "game", cascade = ALL, fetch = EAGER)` `Set<TierScheduleEntry> tierSchedule`; `getTierSchedule()`; `void addTierEntry(int tierRank, Instant effectiveFrom, Instant createdAt)`. |
| `GameService` | `Integer currentTierRank(Game game, Instant now)`: the `tierRank` of the entry with the latest `effectiveFrom` not after `now`; null when none is in effect. `UpcomingTierChange upcomingTierChange(Game game, Instant now)`: the entry with the earliest `effectiveFrom` after `now`, or null. `isVisible` also requires a tier in effect. `getAccessRules`: 404 when no tier is in effect. Everything else reads the tier only through `currentTierRank` (E-2). |
| `dto.UpcomingTierChange` | `record UpcomingTierChange(int tierRank, Instant effectiveFrom)`. |
| `dto.GameDetailResponse` | adds `UpcomingTierChange upcomingTierChange` as its last component (null when none). |
| `DataSeeder` (catalog) | every seeded game gets one entry (`effectiveFrom` = 2000-01-01T00:00:00Z) with its tier; "Hollow Crown of Vael" (tier 3) also gets a tier-2 entry at startup + 10 days. Only on an empty catalog, as before. |
| Web `dto.GameDetail` | adds `UpcomingTierChange upcomingTierChange` (web `dto.UpcomingTierChange(int tierRank, Instant effectiveFrom)`). |
| Web game page | When set: "Moves to {plan} on {MMM d, yyyy}" (plan name for the new tier from the plans list, date in UTC, for example "Moves to Premium on Dec 17, 2026"). |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | `currentTierRank`: one entry → its tier; a future entry not yet in effect → the older tier; at exactly its `effectiveFrom` → the new tier; no effective entry → null and the game is hidden (search, detail 404, access-rules 404). | Behavior 2, 5; Done 2 |
| AC-2 | `upcomingTierChange` is null with no future entry and filled (earliest future entry) with one; `GET /api/v1/games/{id}` returns it. | Behavior 4; Done 3 |
| AC-3 | Summaries, the tier filter (`tier=2` shows tiers 1 and 2, D-64) and access-rules use the current tier. | Behavior 3; Done 5 |
| AC-4 | V3 keeps every game's tier: after migrating a `v1.0-demo` volume, each game's current tier equals its old `tier_rank` (evidence). | Behavior 1; Done 4 |
| AC-5 | Seed: every game has an entry; Hollow Crown of Vael has a future tier-2 entry 10 days ahead; the game page shows "Moves to Premium on …". | Behavior 6, 7 |
| AC-6 | `scripts/verify.sh` passes, including the tier-3 upgrade messages for Starfall Cartographers. | Done 1, 6 |
