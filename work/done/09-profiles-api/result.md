# Result: 09-profiles-api

**Status:** done · SPEC-R2 4.4 (and 3.4 `profileId`); REQ-ACC-032 to 037, 039, 040; D-89

## What was built
- Auth: V8 `profile` table (one profile per existing account); `/api/v1/accounts/{id}/profiles`
  list (own or ADMIN), create (max 5, 409), rename/avatar, delete (never the last, audited
  `PROFILE_DELETED`), select (stores the profile on the refresh token, new access token with
  `profileId`). Registration (both contracts) and the seeded admin get a first profile; login
  puts `profileId` in the token when there is exactly one; refresh keeps it; `/api/users/me`
  adds `selectedProfileId` and `profileCount`.
- Tests: 239 → 257.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 69 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 10 passed, 0 failed, 0 skipped`.

## Known gaps
- Deleting a profile does not yet clear Catalog data (run 14); tokens with a deleted profile live up to 15 minutes; TD-18.

## Other ideas (not built)
- Audit profile creation and renames too.
