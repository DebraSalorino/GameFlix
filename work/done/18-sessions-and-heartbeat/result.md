# Result: 18-sessions-and-heartbeat

**Status:** done · SPEC-R2 7.6, 8.2, 8.4, 8.5; REQ-ACC-039; REQ-ENT-015 to 023; REQ-CAT-008; D-98

## What was built
- Subscription: sessions need a profile and keep profile and device (V6); after a grant the play is
  recorded in Catalog; `POST /api/v1/sessions/{id}/heartbeat` re-checks conditions 1–4 and ends the
  session with the reason (a game no longer published → LICENSE_EXPIRED); stale sessions closed by
  the job; `DELETE /api/v1/sessions` ends all.
- Web: device from the User-Agent; play without a profile → picker; heartbeat route and
  `heartbeat.js` (37 lines, the only JavaScript); account table with profile, device, last seen.
- Flow checks: 108. Unit tests: tests 357 failures 0 errors 0 skipped 0 {'subscription-service': 178, 'web-frontend': 179} plus auth 122, catalog 141.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 108 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 10 passed, 0 failed, 0 skipped`.

## For Debra to check
- Play a game in a browser for a few minutes: the session stays on the account page; after canceling
  and time travel the playing page shows the reason.

## Known gaps
- No version column on `play_session` (KNOWN_LIMITATIONS).
