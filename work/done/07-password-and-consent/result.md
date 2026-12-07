# Result: 07-password-and-consent

**Status:** done · SPEC-R2 4.3, 4.5, 8.2; REQ-ACC-029, 031; REQ-DAT-016 to 019; REQ-CMP-004 to 006; D-86

## What was built
- Auth: `PUT /api/v1/users/me/password` (one bcrypt check; new hash; all refresh tokens revoked in one
  versioned UPDATE; PASSWORD_CHANGED audited; retries on a parallel save) and
  `PUT /api/v1/users/me/marketing-consent`; `marketingConsent` on register and `/api/users/me`; V7 columns.
- Frontend: unticked consent box on register; account page Security (change password, field-level errors)
  and Privacy (consent toggle); `/login?passwordChanged` notice. 11 new flow checks (69).
- Tests: 206 → 0.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 69 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 17 passed, 0 failed, 0 skipped`.

## Known gaps
- No password reset by email or change notice (D-65); access tokens on other devices live up to 15 minutes.

## Other ideas (not built)
- Show the consent date and policy version on the account page.
