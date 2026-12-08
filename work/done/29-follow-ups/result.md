# Result: 29-follow-ups

**Status:** done, 2026-12-07. Debra's follow-ups (prompt P-10), decided on Claude (chat)'s
recommendation: D-111, D-112, D-113.

| Item | Result | Evidence |
|---|---|---|
| 1. `user_id` indexes | Only Subscription lacked them. `V8__user_id_indexes.sql`: `play_session (user_id, ended_at)`, `subscription (user_id, status)`; `schema.sql` regenerated; every `user_id` column now leads an index. After `scripts/demo-reset.sh`, `tools/LoadCheck.java`: search p95 92 ms, plans 12, page 96, play p95 116 ms (MISS, < 100), play p99 159 ms (PASS, was 309). A second run with 32,298 sessions at start: play p95 109, p99 147, so growth no longer slows play. Part of the gain was stack-wide (search and page also sped up), so the share due to the indexes is not isolated. | `docs/PERFORMANCE.md` "After the indexes (run 29)", `docs/evidence/load-check-after-indexes*.txt` |
| 2. Jobs switch | `compose.yaml` passes `GAMEFLIX_JOBS_ENABLED` (default `true`) to auth and subscription; `.env.example` documents it; both properties comments corrected; README, RUNBOOK. `make-env.sh` deliberately does not write it (it would reach the tests; A-1). | live `printenv` = `true` in both |
| 3. Search | `GameService.searchScore` + `wordLevel`: each word by word start (2) or typo (1); every word must match; score = lowest level. "embr was" finds Ember Wastes Run (score 1). SPEC-R2 6.4 updated. | 5 new `GameServiceTest` tests, flow check `per-word search` |

**Verify:** full `scripts/verify.sh` PASS: 943 tests, flow check 146 of 146. `acceptance.sh` 61 of
61; runs 26 to 28's acceptance scripts pass (three checks adjusted, A-2).

**Review:** 1 blocker (make-env.sh writing the key into `.env` would switch the jobs on in the auth
tests), 1 should-fix (the "twice as fast" claim), 6 nits; all fixed except the optional extra test
(`review.md`).

**Open:** play p95 < 100 ms still missed (TD-28: synchronous play history, connection pool).
