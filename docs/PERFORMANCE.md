# Performance

One run of `tools/LoadCheck.java` against this project's Compose stack (run 27-performance-check;
docs/SPEC-R2.md 9.3; REQ-PRF-001 to 006). The numbers are **reported, not enforced**: CI does not
run the check (out of scope), and nothing was tuned to meet them.

## How it was measured
- **When and where:** 2026-12-07, Debra's Mac (Apple M5 Max, 18 cores, 128 GB; Docker Desktop with
  18 CPUs and about 8 GB), commit `96edb52` with `tools/LoadCheck.java` as committed in `74bcb53`, the stack as `scripts/verify.sh` left it (all five
  containers healthy). The load generator ran on the same Mac, so it competed with the stack for CPU.
- **Load:** 100 concurrent virtual users per target, each sending requests back to back for 30
  seconds; one target after the other. Percentiles are nearest-rank (the 95th of 1 to 100 is 95;
  the tool checks this at start-up).
- **Users:** 100 new accounts, each with a paid Essential plan, created through Auth's API before the
  load starts. Play starts a session for game 1 (timed) and ends it again (not timed).
- **Full output:** `docs/evidence/load-check.txt`.

## Results

| Threshold (SRS) | Target | Requests | Errors | Measured | Result |
|---|---|---|---|---|---|
| Catalog search p95 < 300 ms | `GET /api/v1/games?q=ember` | 21672 | 0 | p95 146 ms | PASS |
| Ordinary API request p95 < 500 ms | `GET /api/v1/plans` | 705792 | 0 | p95 10 ms | PASS |
| Page p95 < 1200 ms | `GET /` (home page, signed out) | 23608 | 0 | p95 190 ms | PASS |
| Entitlement check p95 < 100 ms | `POST /api/v1/sessions` | 19035 | 0 | p95 202 ms | MISS |
| Entitlement check p99 < 250 ms | `POST /api/v1/sessions` | 19035 | 0 | p99 267 ms | MISS |

An earlier trial run on the same stack the same evening (not saved as evidence) measured play at
p95 145 ms and p99 195 ms: the p99 line passed there, the p95 line missed in both runs. Numbers
from a laptop that also runs the load generator vary by tens of milliseconds between runs.

## What missed and the likely reason
**Starting a session (the entitlement check) is slower than 100 ms at p95.** It is the only
target that writes. Each start (`EntitlementService.startSession`):
1. reads the game's access rules (cached for 60 seconds since run 19, so mostly in memory, TD-08);
2. reads the user's subscription and plan and counts the active sessions (conditions 1 to 5);
3. inserts a `play_session` row;
4. calls Catalog **synchronously** to record the play in the profile's history (`recordPlay`), which
   is another HTTP call and another database write in a second service.

With 100 users at once these share each service's database connection pool (Spring Boot's default
of 10 connections, not changed in this project), so requests queue for a connection. The likely
fixes, none made here (tuning is out of scope): record the play history asynchronously or after the
response; a larger connection pool; an index check on the active-session count query.

**Search passed**, although it still loads every game and filters in Java (TD-05): the catalog
holds only 12 games. It would slow down as the catalog grows.

## How to run it again
```bash
docker compose up -d --wait          # the stack must be running
java tools/LoadCheck.java            # about 2.5 minutes; prints the five lines above
```
Each run adds 100 test accounts with subscriptions; `scripts/demo-reset.sh` removes them (and every
other account). If the stack is not running it prints `GameFlix is not reachable at
http://localhost:8081` and exits 1.
