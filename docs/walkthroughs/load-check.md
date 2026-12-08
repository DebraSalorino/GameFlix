# Walkthrough: the load check (run 27)

SPEC-R2 9.3; REQ-PRF-001 to 006. Run: `java tools/LoadCheck.java` (stack running).

| Step | `tools/LoadCheck.java` · method | What happens |
|---|---|---|
| 1 | `main` → `percentileSelfTestPasses` | The nearest-rank `percentile` of 1 to 100 must give 95 (and 99 for the 99th); otherwise exit 1. |
| 2 | `main` → `reachable` | `GET <url>/actuator/health` on web, Auth, Catalog, Subscription; the first that does not answer → `GameFlix is not reachable at <url>`, exit 1, no stack trace. |
| 3 | `createUsers` → `createUser` | On 100 virtual threads: `POST /api/auth/register`, `POST /api/auth/login` (token with the one profile), `POST /api/v1/subscriptions/checkout` (Essential, monthly), `.../payment-confirmation` `PAID`. Auth's API is not rate-limited, the frontend's `/register` page is (`RATE_LIMIT_REGISTER_PER_IP`). |
| 4 | `drive` | One target at a time: 100 virtual threads send requests back to back for 30 s; each keeps its own list of times (no locks). |
| 5 | `timed`, `play` | GETs are timed whole. `play` times only `POST /api/v1/sessions` (the five-condition access decision), then ends the session with `DELETE` so the Essential plan's one-session limit does not refuse the next start. |
| 6 | `printReport` → `printLine` | Requests, errors, p95, p99, the threshold and PASS or MISS; any error makes a MISS. Exit 0. |

Results and the reason for the miss: `docs/PERFORMANCE.md`; output: `docs/evidence/load-check.txt`.
