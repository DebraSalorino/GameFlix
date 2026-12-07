# Result: 04-key-ids-and-service-token

**Status:** done · SPEC-R2 3.3 to 3.6; D-71, D-82

## What was built
- Auth: `kid` (JWT_KEY_ID, default k1) in every token header; `TokenService.issueServiceToken(userId)`
  (role SERVICE, 60 s); encoder key labelled with the id; jobs switch.
- Catalog and Subscription: `KeyIdJwtDecoder` (current key, or previous key during a rotation;
  unknown kid 401); startup checks for the previous secret; `/api/v1/internal/**` SERVICE only and
  every other signed-in path USER/ADMIN only (also in Auth); `CurrentUser.profileId` (Catalog gets
  `CurrentUser`, reversing D-39); Subscription jobs switch.
- `.env.example`, `compose.yaml`, `make-env.sh` (appends missing non-secret keys); `docs/RUNBOOK.md`.
- Tests: 126 → 0.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 55 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 25 passed, 0 failed, 0 skipped`.

## Known gaps
- Auth checks its own /api/users/me with the current key only (rotation signs a user out of that page once; RUNBOOK).
- Subscription has no full-context test; the first one must set `gameflix.jobs.enabled=false`.
- Five test fixtures were corrected (assumptions.md item 1).

## Other ideas (not built)
- A rotation rehearsal script that switches keys on a throwaway stack and runs the flow check.
