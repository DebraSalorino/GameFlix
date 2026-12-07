# Sessions: profile, heartbeat and stale sessions

## Goal
Tie sessions to a profile, keep them alive with a heartbeat that re-checks access, and close
stale ones (REQ-ACC-039; REQ-ENT-015 to 023; REQ-CAT-008). SPEC-R2 sections 7.6 and 8.5.

## Who it is for
Players, and account holders reviewing who is playing.

## Behavior
- `POST /api/v1/sessions` needs `profileId` in the token; without it → 409
  `{"message":"Choose a profile first"}`. Body may carry `device` (up to 200 characters,
  for example "Chrome on macOS"). The 201 body adds `"heartbeatIntervalSeconds":60`. After the
  grant it calls Catalog `POST /api/v1/play-history`; if that fails, log it and still return
  201.
- `POST /api/v1/sessions/{id}/heartbeat`, owner only:
  - session ended or stale → 409 `{"message":"This session has ended"}`;
  - conditions 1 to 4 re-checked (not the session limit). Example: the subscription became
    PAST_DUE → the session ends with `end_reason` NO_SUBSCRIPTION and the answer is 403
    `{"reasonCode":"NO_SUBSCRIPTION","message":"Subscribe to play this game."}`;
  - all pass → `last_seen_at` = now, 200 `{"sessionId","lastSeenAt"}`;
  - Catalog unreachable → 503 and the session is left as it is.
- A session with a heartbeat every 60 seconds is still active after 10 minutes. One with none
  stops counting after 180 seconds (unchanged) and `LifecycleJob` →
  `SessionService.closeStale(now)` sets `ended_at` and `end_reason` STALE.
- `GET /api/v1/sessions` adds `profileId` and `device`. `DELETE /api/v1/sessions` (no id) ends
  all of the caller's active sessions → 204. Ending one by id sets `end_reason` USER_ENDED.
- Frontend: play needs a selected profile (redirect to `/profiles`); it sends a short device
  description derived from the User-Agent; the playing page loads
  `static/js/heartbeat.js`, which every 60 seconds posts to
  `/play/sessions/{id}/heartbeat`. On 403 it shows the denial message and stops; on 409 it
  shows "This session has ended." and stops; on a network error it tries again next time.
  The account page's session table shows profile name, device, started and last seen.

## Out of scope
The access-rules cache and overrides (run 19).

## Constraints
Migration adds `profile_id`, `device`, `end_reason` to `play_session`. The heartbeat only
updates `last_seen_at` (E-6). The script is under 40 lines, commented for a learner, and is
the only JavaScript in the project. `closeStale` does not change the read-time rule that
counts sessions (D-08 stands for counting).

## Depends on
10-profiles-pages, 14-play-history, 16-renewal-and-grace.

## Done when
1. `scripts/verify.sh` passes.
2. `EntitlementServiceTest` / session tests: one per heartbeat case above, including each of
   the four reason codes ending the session.
3. A test proves a play-history failure does not fail the grant.
4. A test proves `closeStale` closes a session idle for 181 seconds and leaves one idle for
   179.
5. A test proves a start without `profileId` is 409.
6. `flow-check.sh` gains: start a session, post a heartbeat through the frontend, see the
   game on `/history`.
7. `wc -l web-frontend/src/main/resources/static/js/heartbeat.js` is under 40.
