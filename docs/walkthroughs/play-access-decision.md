# Walkthrough: play a game — the access decision (M-05) and sessions (M-06)

SPEC: docs/SPEC.md section 7, "Access decision". Rules E-3 and E-6.

## `POST /api/v1/sessions` `{"gameId":9}` with `Authorization: Bearer <token>`

| Step | File · method | What happens |
|---|---|---|
| 1 | Security (see `subscribe-and-checkout.md`) | Token verified; `CurrentUser` built (userId, role, region). |
| 2 | `dto/StartSessionRequest` + `@Valid` | `gameId` required and positive. |
| 3 | `SessionController.startSession` | Passes the user, the game id and the raw `Authorization` header to the service. |
| 4 | `EntitlementService.startSession` | Reads the clock once (`now`). |
| 5 | `CatalogClient.getAccessRules` | `RestClient` GET `{CATALOG_BASE_URL}/api/v1/games/9/access-rules`, forwarding the caller's header (Catalog checks the same token). 404 (no such game, or a game that is not PUBLISHED, D-63) → `ApiException(404, "Game not found")`. Connection refused, timeout (2 s connect, 5 s read), 5xx, other 4xx, or an empty body → `ApiException(503, "GameFlix cannot check access right now. Please try again.")`. Nothing below runs, so nothing is granted without the rules. |
| 6 | condition 1 `grantsAccess(subscription, now)` | Latest ACTIVE subscription must exist and its `period_end` be after now. Else 403 `NO_SUBSCRIPTION` "Subscribe to play this game." |
| 7 | condition 2 `tierCovers(plan, rules)` | `plan.tierRank >= rules.tierRank`. Else 403 `TIER_TOO_LOW` "This game is included with {plan}. Upgrade to play." — `{plan}` is the cheapest plan whose tier reaches the game's (`PlanRepository.findFirstByTierRankGreaterThanEqualOrderByTierRankAsc`). |
| 8 | condition 3 `licenseActive(rules, now)` | `licenseStart <= now < licenseEnd` (missing dates fail). Else 403 `LICENSE_EXPIRED`. |
| 9 | condition 4 `regionPermitted(user, rules)` | The token's region is in `permittedRegions` (missing fails). Else 403 `REGION_BLOCKED`. |
| 10 | condition 5 `underSessionLimit(user, plan, now)` | Counts the user's open sessions that are `isActive` (not ended and `last_seen_at` within `gameflix.session.stale-seconds`, default 180). Must be fewer than `plan.concurrentSessions`. Else 403 `SESSION_LIMIT` with the singular or plural message. |
| 11 | grant | Saves `PlaySession(userId, gameId, title, now)` with `last_seen_at = started_at` (rule E-6). 201 `{"sessionId","gameId","gameTitle","startedAt"}`. |
| 12 | `GlobalExceptionHandler.handlePlayDenied` | A denial becomes 403 `{"reasonCode","message"}`. |

Each condition is its own private method (rule E-3), checked in order; the first failure stops.

## `GET /api/v1/sessions` and `DELETE /api/v1/sessions/{id}` (M-06)
`EntitlementService.listActiveSessions`: open sessions newest first, kept only if `isActive`.
`EntitlementService.endSession`: missing → 404 "Session not found"; another user's → 403;
otherwise `PlaySession.end(now)` sets `ended_at` → 204.

Limitation (D-21): there is no heartbeat endpoint, so a session stops counting 180 seconds after
it starts unless ended sooner.

Evidence: `docs/evidence/phase-3.txt` (all five codes, 201, 503 with Catalog stopped).
Tests: `EntitlementServiceTest` (8).
