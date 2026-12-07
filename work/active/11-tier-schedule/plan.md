# Plan: 11-tier-schedule

| Step | What | Files |
|---|---|---|
| 1 | V3 migration; `TierScheduleEntry`; `Game` schedule instead of `tierRank`. | catalog |
| 2 | `GameService.currentTierRank` from the schedule (null = hidden), `upcomingTierChange`; detail DTO; access-rules 404 without a tier. | catalog |
| 3 | Seeder entries + Hollow Crown's future entry. | catalog |
| 4 | Web: `GameDetail.upcomingTierChange`, "Moves to {plan} on {date}". | web |
| 5 | v1.0-demo migration evidence; flow check; records. | evidence, scripts, records |
