# Result: 06-refresh-tokens

**Status:** done · SPEC-R2 4.1, 4.3, 8.1; REQ-SEC-003 to 006 (no Secure); ADR-006; D-85

## What was built
- Auth: `refresh_token` (V5, version column V6); `RefreshTokenService` (32 random bytes Base64URL, SHA-256 stored,
  7 days, rotation in a family, reuse — including two uses at the same moment — revokes the family);
  login body gains `refreshToken`/`refreshExpiresAt`; `POST /api/v1/auth/refresh` (401 "Please sign in again")
  and `POST /api/v1/auth/logout` (204 always).
- Frontend: `gf_token` (840 s) + `gf_refresh` (7 days) in `TokenCookie`; `RefreshInterceptor` renews before a
  page; login/logout/401 handle both cookies. Flow check: 3 new checks (58).
- Tests: 200 → 0.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 58 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 13 passed, 0 failed, 0 skipped`.

## Known gaps
- Access tokens cannot be revoked (15 minutes); two-tab refresh races sign the user out; TD-14 to TD-16.

## Other ideas (not built)
- Refresh shortly before the access cookie expires instead of after; a cleanup job for old rows.
