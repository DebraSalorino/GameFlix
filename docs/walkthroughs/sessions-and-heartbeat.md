# Walkthrough: sessions, heartbeat and stale sessions (run 18)

SPEC-R2 7.6, 8.5; REQ-ACC-039; REQ-ENT-015 to 023; REQ-CAT-008; rules E-3, E-6; D-98.

## Starting to play
| Step | File · method | What happens |
|---|---|---|
| 1 | web `SubscriptionPageController.play` | `deviceFrom(User-Agent)` ("Chrome on macOS") → `SubscriptionClient.startSession(token, gameId, device)`. A 409 "Choose a profile first" → `/profiles`. |
| 2 | `EntitlementService.startSession` | No `profileId` → 409. Catalog rules (503 if down). `checkConditionsOneToFour` (subscription, tier, license, region), then the session limit. Saves `PlaySession(user, profile, game, title, device, now)`. |
| 3 | `CatalogClient.recordPlay` | `POST /api/v1/play-history` with the user's token → the game appears on the profile's `/history`. A failure is logged; the 201 stands. The answer carries `heartbeatIntervalSeconds` 60. |

## Every 60 seconds
| Step | File · method | What happens |
|---|---|---|
| 1 | `static/js/heartbeat.js` | Reads `data-session-id` and `data-interval-seconds` from its own `<script>` tag; `setInterval` posts `/play/sessions/{id}/heartbeat`. |
| 2 | web `SubscriptionPageController.heartbeat` | Forwards with the cookie's token (the script never sees it); passes 200 and every 4xx with its JSON through; 401 → "Please sign in again"; 5xx → 503. |
| 3 | `EntitlementService.heartbeat` | Owner only; ended or stale → 409 "This session has ended". Rules again (503 leaves the session alone); `checkConditionsOneToFour`: a failure ends the session with that reason code (`end_reason`) and answers 403; otherwise `PlaySession.seen(now)` updates only `last_seen_at` (E-6). |
| 4 | `heartbeat.js` | 403 → shows the message and stops; 401 → "Please sign in again."; 409 or any other 4xx → "This session has ended." and stops; network error or 5xx → tries again next time. A game no longer published at all ends as LICENSE_EXPIRED (403). |

## Stale sessions
`LifecycleJob.run` → `EntitlementService.closeStale(now)`: open sessions last seen before
`now − gameflix.session.stale-seconds` (180) get `ended_at` = now and `end_reason` STALE. Counting
still uses the read-time rule (`isActive`, D-08). Ending by id sets USER_ENDED; `DELETE
/api/v1/sessions` ends all of the caller's sessions. The account page lists profile, device,
started and last seen.

Tests: `EntitlementServiceTest`, `LifecycleJobTest`, `SessionHeartbeatControllerTest`,
`PlayHeartbeatTest`, `SessionsPagesWebTest`, `HeartbeatScriptTest`; flow check
`check_heartbeat_and_history`.
