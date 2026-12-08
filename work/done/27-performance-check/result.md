# Result: 27-performance-check

**Done.** `tools/LoadCheck.java` (one Java 21 file, no dependencies, virtual threads) checks its
percentile method, checks the stack answers, creates 100 subscribed test users through the APIs and
drives 100 concurrent users for 30 seconds each against catalog search, the plans list, the home page
and play, printing p95/p99 beside each SRS threshold with PASS or MISS (D-110).

| Threshold | Measured | Result |
|---|---|---|
| Catalog search p95 < 300 ms | 155 ms | PASS |
| Ordinary API p95 < 500 ms | 11 ms | PASS |
| Page p95 < 1200 ms | 195 ms | PASS |
| Entitlement p95 < 100 ms | 236 ms | MISS |
| Entitlement p99 < 250 ms | 309 ms | MISS |

Likely cause of the miss: no `user_id` index on `play_session` (the table grows with every session),
plus a synchronous play-history call to Catalog (TD-28). Nothing tuned (out of scope).

- With the stack stopped: `GameFlix is not reachable at http://localhost:8081`, exit 1, no stack trace.
- Acceptance: 32/32. Final `scripts/verify.sh` (full): PASS, `TOTAL: 145 passed, 0 failed`, `VERIFY FULL: PASS`.
- Review: 0 blockers, 3 should-fix, 11 nits; all should-fix and most nits fixed (`review.md`).
- Evidence: `docs/evidence/load-check.txt`, `docs/evidence/load-check-earlier-runs.txt`.

## Known gaps
- One laptop, load generator on the same machine; numbers vary between runs and grow with the data.
- Not run in CI (out of scope).

## Other ideas (not built)
- The `user_id` indexes (a small Flyway migration) and asynchronous play history, then re-measure.
