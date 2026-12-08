# Spec: 27-performance-check

SPEC-R2 9.3; REQ-PRF-001 to 006 (reported, not enforced). Every criterion traces to `idea.md`.

## Contract

| Item | Shape |
|---|---|
| `tools/LoadCheck.java` | One Java 21 source file, no package, no dependency (only `java.net.http.HttpClient` and virtual threads), run as `java tools/LoadCheck.java [web auth catalog subscription]` with defaults `http://localhost:8081`, `:8080`, `:8082`, `:8083`. Javadoc and learner comments as in the services; the header explains the registration rate limit (`RATE_LIMIT_REGISTER_PER_IP`). |
| Start-up | Prints `Percentile self-test: the 95th percentile of 1 to 100 is 95. OK` (nearest-rank method); if the self-test fails, says so and exits 1. Then checks `<base>/actuator/health` answers on each of the four URLs, web first; the first that does not → prints exactly `GameFlix is not reachable at <url>` and exits 1, with no stack trace. |
| Setup | 100 users created through Auth's API (`POST /api/auth/register`, then `POST /api/auth/login`), each buys Essential monthly (`POST /api/v1/subscriptions/checkout`, then `.../payment-confirmation` with `PAID`). A failing step prints one line `Setup failed: ...` and exits 1. |
| Load | Per target, 100 virtual users send requests back to back for 30 seconds: catalog search `GET <catalog>/api/v1/games?q=ember`; plans list `GET <subscription>/api/v1/plans`; home page `GET <web>/`; play `POST <subscription>/api/v1/sessions` for game 1 (only this call timed; the session is then ended with `DELETE`, not timed). |
| Report | A header line, then five lines, each: target, requests, errors, p95 ms, p99 ms, threshold, `PASS` or `MISS`: catalog search p95 < 300; plans list (ordinary API) p95 < 500; home page p95 < 1200; play p95 < 100; play p99 < 250. A target with any error is `MISS`. Exit 0 after a run (whatever the results). |
| `docs/PERFORMANCE.md` | How it was run (machine, date, stack state); one table row per threshold with the measured value and PASS or MISS; what missed and the likely reason; how to rerun. |
| `docs/evidence/load-check.txt` | The full output of one run against this Mac's stack. |

## Acceptance criteria

- **AC-1** `java tools/LoadCheck.java http://localhost:1 http://localhost:1 http://localhost:1 http://localhost:1`
  exits 1 and prints `GameFlix is not reachable at http://localhost:1`, with no `Exception` and no
  `\tat ` stack line ("Done when" 3).
- **AC-2** Every run prints the percentile self-test line before anything else ("Done when" 5).
- **AC-3** The file uses no package outside `java.*`, declares no `package`, and has no `var`.
- **AC-4** Against the running stack it exits 0 and prints the five report lines, each ending PASS
  or MISS; that output is `docs/evidence/load-check.txt` ("Done when" 2).
- **AC-5** `docs/PERFORMANCE.md` has one row per threshold (five) with a measured value and PASS or
  MISS, matching `docs/evidence/load-check.txt` ("Done when" 4).
- **AC-6** `scripts/verify.sh` passes (full) ("Done when" 1).
