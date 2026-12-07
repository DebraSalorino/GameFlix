# Result: 14-play-history

**Status:** done · SPEC-R2 4.4, 6.3, 6.5, 8.2; REQ-CAT-007, 008, 019; REQ-ACC-035; D-93

## What was built
- Catalog: V5 `play_history`; `POST/GET /api/v1/play-history`; public `GET /api/v1/games/popular`;
  `DELETE /api/v1/profiles/{id}/library` (only the token's own account).
- Auth: deleting a profile first deletes its library in Catalog (user's token, correlation headers);
  any failure → 503 and nothing deleted.
- Web: `/history`, "Popular on GameFlix" on the no-results page, "History" in the navigation.
- Flow checks: 88. Tests: 378 → 428.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 88 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 12 passed, 0 failed, 0 skipped`.

## Known gaps
- Plays are recorded only from run 18; simultaneous repeat plays can undercount (TD-21).
