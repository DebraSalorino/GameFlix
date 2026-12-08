# Performance

One run of `tools/LoadCheck.java` against this project's Compose stack (run 27-performance-check;
docs/SPEC-R2.md 9.3; REQ-PRF-001 to 006). The numbers are **reported, not enforced**: CI does not
run the check (out of scope), and nothing was tuned to meet them.

## How it was measured
- **When and where:** 2026-12-07 22:40 EST, Debra's Mac (Apple M5 Max, 18 cores, 128 GB; Docker
  Desktop with 18 CPUs and about 8 GB), `tools/LoadCheck.java` as committed in `6d25505`, the stack
  as `scripts/verify.sh` left it (all five containers healthy, database not reset: 45,727
  `play_session` rows before the run). The load generator ran on the same Mac, so it competed with
  the stack for CPU.
- **Load:** 100 concurrent virtual users per target, each sending requests back to back for 30
  seconds; one target after the other. Percentiles are nearest-rank (the 95th of 1 to 100 is 95;
  the tool checks this at start-up).
- **Users:** 100 new accounts, each with a paid Essential plan, created through Auth's API before the
  load starts. Play starts a session for game 1 (timed) and ends it again (not timed).
- **Full output:** `docs/evidence/load-check.txt`; two earlier runs the same evening:
  `docs/evidence/load-check-earlier-runs.txt`.

## Results

| Threshold (SRS) | Target | Requests | Errors | Measured | Result |
|---|---|---|---|---|---|
| Catalog search p95 < 300 ms | `GET /api/v1/games?q=ember` | 20503 | 0 | p95 155 ms | PASS |
| Ordinary API request p95 < 500 ms | `GET /api/v1/plans` | 690936 | 0 | p95 11 ms | PASS |
| Page p95 < 1200 ms | `GET /` (home page, signed out) | 23127 | 0 | p95 195 ms | PASS |
| Entitlement check p95 < 100 ms | `POST /api/v1/sessions` | 15539 | 0 | p95 236 ms | MISS |
| Entitlement check p99 < 250 ms | `POST /api/v1/sessions` | 15539 | 0 | p99 309 ms | MISS |

The plans list is the lightest public endpoint (no token, no database join), so its result says
little about heavier signed-in API calls.

## The trend across three runs that evening

| Run | `play_session` rows at start (about) | Play p95 | Play p99 |
|---|---|---|---|
| A (trial) | a few hundred | 145 ms | 195 ms |
| B | about 26,700 | 202 ms | 267 ms |
| Final | 45,727 | 236 ms | 309 ms |

Each run adds about 15,000 to 26,000 session rows (start counts are worked back from the final count and each run's play requests) (a session that ends keeps its row), and play gets
slower as the table grows; the other targets stay about the same.

## What missed and the likely reason
**Starting a session (the entitlement check) is slower than 100 ms at p95 and 250 ms at p99.**
Each start (`EntitlementService.startSession`):
1. reads the game's access rules (cached for 60 seconds since run 19, so mostly in memory, TD-08);
2. reads the user's subscriptions and plan (conditions 1 to 4);
3. **lists the user's sessions to count the active ones (condition 5). `play_session` has no index
   on `user_id`** (only its primary key; migration V1 created it, V6 only added columns), so MySQL
   reads the whole table on every start, and the table only grows. `subscription` has no
   `user_id` index either. This is the most likely main cause, and it matches the trend above;
4. inserts a `play_session` row;
5. calls Catalog **synchronously** to record the play in the profile's history (`recordPlay`): a
   second HTTP call and a database write in another service, inside the timed request.

Each service also uses Spring Boot's default pool of 10 database connections (not changed in this
project); the untimed session end writes too. Waiting for a connection may add time, but it was
not measured.

The likely fixes, none made here (tuning is out of scope): an index on `play_session (user_id,
ended_at)` and on `subscription (user_id)` in a new Flyway migration; recording the play history
after the response; then measure again and size the pool from the result (TD-28).

**Search passed**, although it still loads every game and filters in Java (TD-05): the catalog
holds 100 games since run 31 (measured with 12). It would slow down as the catalog grows.

## After the indexes (run 29)

Run 29 (D-111) added `V8__user_id_indexes.sql` in Subscription: `play_session (user_id, ended_at)`
and `subscription (user_id, status)`. Then `scripts/demo-reset.sh` (seed data only) and the same
`java tools/LoadCheck.java`, at 2026-12-07 23:12 EST on the same Mac
(`docs/evidence/load-check-after-indexes.txt`).

| Threshold (SRS) | Run 27 (before, 45,727 sessions at start) | Result | Run 29 (after the indexes, fresh data) | Result |
|---|---|---|---|---|
| Catalog search p95 < 300 ms | 155 ms | PASS | 92 ms | PASS |
| Ordinary API request p95 < 500 ms | 11 ms | PASS | 12 ms | PASS |
| Page p95 < 1200 ms | 195 ms | PASS | 96 ms | PASS |
| Entitlement check p95 < 100 ms | 236 ms | MISS | 116 ms | MISS |
| Entitlement check p99 < 250 ms | 309 ms | MISS | 159 ms | PASS |

**What the evidence shows:** the p99 threshold for starting a session now passes (309 to 159 ms),
and a growing session table no longer slows play down. Without the index, play p95 rose with the
table (145, 202, then 236 ms at 45,727 rows, earlier table); with it, play stayed at 116 ms from an
empty table and 109 ms on a second run on the same stack without a reset, starting with 32,298
sessions (`docs/evidence/load-check-after-indexes-second-run.txt`). p95 still misses 100 ms.

**What it does not show:** how much of the drop from 236 to 116 ms is the indexes alone. Every
target got faster, including catalog search (155 to 92 ms) and the home page (195 to 96 ms), which
never touch the new indexes; the containers and the database were new, and the two runs were not
otherwise controlled. Play's gain at similar table sizes is close to that stack-wide gain.

**What remains for p95 < 100 ms:** the synchronous play-history call to Catalog inside the timed
request and the connection pool (TD-28); not changed here.

## How to run it again
```bash
docker compose up -d --wait          # the stack must be running
java tools/LoadCheck.java            # about 2.5 minutes; prints the five lines above
```
Each run adds 100 test accounts with subscriptions and thousands of finished sessions and history
rows, which slow the next run; `scripts/demo-reset.sh` removes them (and every other account). If the stack is not running it prints `GameFlix is not reachable at
http://localhost:8081` and exits 1.
