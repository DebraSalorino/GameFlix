# Spec: 18-sessions-and-heartbeat

SPEC-R2 7.6, 8.2 (account sessions, play), 8.4, 8.5; REQ-ACC-039; REQ-ENT-015 to 023; REQ-CAT-008;
rules E-3, E-6; D-08 (counting rule stands). Every criterion traces to `idea.md`.

The SPEC names the stale-session method `SessionService.closeStale`; sessions have lived in
`EntitlementService` since release 1, so `heartbeat`, `closeStale` and `endAllSessions` go there
(no new class; logged as a decision).

## Contract: subscription-service (`com.gameflix.subscription`)

| Type | Shape |
|---|---|
| Migration `V6__session_profile_device.sql` | `play_session` gains `profile_id` BIGINT NULL, `device` VARCHAR(200) NULL, `end_reason` VARCHAR(30) NULL. |
| `PlaySession` | constructor becomes `PlaySession(Long userId, Long profileId, Long gameId, String gameTitle, String device, Instant startedAt)` (the old 4-argument one is removed; tests updated); `end(Instant when, String reason)` replaces `end(Instant when)` (keeps the first end, as today); `void seen(Instant when)` sets only `lastSeenAt` (E-6); getters `getProfileId`, `getDevice`, `getEndReason`. |
| `PlaySessionRepository` | adds `List<PlaySession> findByEndedAtIsNullAndLastSeenAtBefore(Instant moment)`. |
| `CatalogClient` | adds `void recordPlay(Long gameId, String authorizationHeader)`: `POST /api/v1/play-history` `{"gameId"}` with the user's own header; any failure throws `ApiException` 503 (the caller logs it). |
| dto | `StartSessionRequest(@NotNull @Positive Long gameId, @Size(max = 200) String device)`; `StartedSessionResponse(Long sessionId, Long gameId, String gameTitle, Instant startedAt, int heartbeatIntervalSeconds)`; `ActiveSessionResponse(Long sessionId, Long gameId, String gameTitle, Instant startedAt, Instant lastSeenAt, Long profileId, String device)`; `HeartbeatResponse(Long sessionId, Instant lastSeenAt)`. |
| `EntitlementService` | `startSession(CurrentUser user, Long gameId, String device, String authorizationHeader)`: no `profileId` → `ApiException` 409 "Choose a profile first" (before calling Catalog); otherwise as today (five conditions); stores `profileId` and `device`; after saving, `catalogClient.recordPlay(gameId, header)` inside a try/catch that logs a failure and still returns; response `heartbeatIntervalSeconds` = 60 (`HEARTBEAT_INTERVAL_SECONDS`). `HeartbeatResponse heartbeat(CurrentUser user, Long sessionId, String authorizationHeader)`: unknown → 404 "Session not found"; another user's → 403 "You can only end your own sessions"; ended or stale (the existing `isActive` rule) → 409 "This session has ended"; then the rules from Catalog (a 503 leaves the session untouched); conditions 1 to 4 checked again exactly as in `startSession` (current subscription + `grantsAccess`, tier, license, region; not the session limit); the first failing one ends the session with `end_reason` = its reason code name and throws `PlayDeniedException` (403 `{"reasonCode","message"}`, same messages as start); all pass → `seen(now)`, saved, 200. `void closeStale(Instant now)`: every session with no `ended_at` and `lastSeenAt` before `now − stale-seconds` → `end(now, "STALE")`, each in its own try/catch. `void endAllSessions(CurrentUser user)`: every open session of the user → `end(now, "USER_ENDED")`. `endSession(user, id)` uses `"USER_ENDED"`. `listActiveSessions` adds `profileId` and `device`. |
| `LifecycleJob` | constructor `LifecycleJob(SubscriptionService subscriptionService, EntitlementService entitlementService, Clock clock)`; `run()` calls `processDue(now)` and `closeStale(now)`, each in its own try/catch. |
| `SessionController` | `POST /api/v1/sessions` passes `request.device()`; `POST /api/v1/sessions/{sessionId}/heartbeat` → 200 `HeartbeatResponse`; `DELETE /api/v1/sessions` (no id) → 204. |

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| dto | `StartedSession` adds `int heartbeatIntervalSeconds`; `ActiveSession` adds `Long profileId, String device`. |
| `SubscriptionClient` | `startSession(String token, Long gameId, String device)` (replaces the 2-argument one); `String heartbeat(String token, Long sessionId)` returns the JSON body on 200 and throws `HttpClientErrorException`/`HttpServerErrorException`/`ResourceAccessException` otherwise. |
| `SubscriptionPageController` | `POST /play/{gameId}`: device from the `User-Agent` header via `static String deviceFrom(String userAgent)` ("{Browser} on {OS}": browsers Edge, Chrome, Firefox, Safari, else "Browser"; systems Windows, macOS, iOS, Android, Linux, else "unknown system"; null/blank → "Unknown device"; at most 200 characters); a 409 "Choose a profile first" from Subscription → `redirect:/profiles`. `POST /play/sessions/{sessionId}/heartbeat` → a JSON passthrough: 200 with Subscription's body; 403 and 409 with Subscription's body; 401 with `{"message":"Please sign in again"}`; any 5xx or unreachable → 503 `{"message":"GameFlix cannot reach one of its services. Please try again."}`. Signature: `ResponseEntity<String> heartbeat(Long sessionId, HttpServletRequest request)`; no cookie → 401. |
| `play.html` | When playing: `<script src="/js/heartbeat.js" defer data-session-id="{id}" data-interval-seconds="{n}">` and a status element `id="heartbeat-status"` with `role="status"` (empty at first). |
| `static/js/heartbeat.js` | Under 40 lines, commented for a learner. Every `data-interval-seconds` seconds it POSTs `/play/sessions/{id}/heartbeat` (same origin; the cookie goes along); 403 → shows the response's `message` in `#heartbeat-status` and stops; 409 → shows "This session has ended." and stops; 401 → shows "Please sign in again." and stops; a network error or 5xx → tries again next time. |
| Account page | The sessions table shows profile name (from the account's profiles; "—" when unknown), device, started and last seen. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Heartbeat: ended or stale → 409; each of NO_SUBSCRIPTION, TIER_TOO_LOW, LICENSE_EXPIRED, REGION_BLOCKED ends the session with that `end_reason` and answers 403; all pass → `lastSeenAt` = now; Catalog down → 503 and the session unchanged; another user's → 403; unknown → 404. | Behavior 2; Done 2 |
| AC-2 | Start without `profileId` → 409 "Choose a profile first"; device and profile stored; `heartbeatIntervalSeconds` 60; a play-history failure still returns 201. | Behavior 1; Done 3, 5 |
| AC-3 | `closeStale` closes a session idle 181 s (STALE) and leaves one idle 179 s; a session with heartbeats stays active; ending by id sets USER_ENDED; `DELETE /api/v1/sessions` ends all. | Behavior 3–4; Done 4 |
| AC-4 | Frontend: device from User-Agent; play without a profile → `/profiles`; the heartbeat route passes statuses through; the script is under 40 lines and handles 403/409/network as stated; the account table shows profile and device. | Behavior 5; Done 7 |
| AC-5 | `flow-check.sh`: start a session, post a heartbeat through the frontend, see the game on `/history`; `scripts/verify.sh` passes. | Done 1, 6 |
