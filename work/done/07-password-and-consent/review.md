# Review: 07-password-and-consent

Reviewer: independent (no part in the build). Scope: `git diff main...HEAD` on
`run/07-password-and-consent` against `spec.md` (contract, AC-1 to AC-8), `idea.md`,
`assumptions.md`, SPEC-R2 4.3, 4.5, 8.2, 8.4, `docs/architecture.md`, `docs/conventions.md`.

What I ran:
- `work/active/07-password-and-consent/acceptance.sh`: 17 passed, 0 failed, 0 skipped
  (including live AC-1 to AC-4 and Flyway version 7).
- `scripts/with-env.sh auth ./mvnw -q test`: all suites green (AuthApiTests 25,
  AccountSettingsServiceTest 3, RefreshTokenServiceRevokeAllTest 1, the rest unchanged).
- `web-frontend ./mvnw -q test`: green.

Checked and found correct: exactly one `matches` in `changePassword` (a unit test checks it);
no password or hash in any audit map; `SERVICE` tokens are refused on both new PUTs (they fall
under `anyRequest().hasAnyRole("USER","ADMIN")`); `UserResponse` only gains a field, so
`/api/auth/register` and `/api/users/me` keep every existing field, and legacy `/register`
returns `MessageResponse` and is untouched; `RegisterRequest.marketingConsent` null is treated
as false; the register checkbox is unticked and separate; a 401 from Auth on the new frontend
POSTs reaches `ServiceErrorHandler` (clear the cookies, `/login?expired`); a missing cookie
redirects to `/login`; the hidden `granted` field renders the opposite of the current state;
the flow-check additions only add checks, run against a new account each time, and do not
weaken old checks; `schema.sql` matches V7; the KNOWN_LIMITATIONS, CHANGELOG and D-86 entries
are accurate. `@Version` on `User` also prevents a stale failed-login save from writing the
old password hash back over a new one, which is the right outcome.

## Findings

### 1. should-fix: revoking all tokens is not atomic, and a refresh running at the same moment can undo it or slip past it
`auth-service/src/main/java/com/gameflix/auth/RefreshTokenService.java:175-184`,
`AccountSettingsService.java:66-73`

`revokeAllForUser` reads every token (`findByUserId`), changes them in memory and calls
`saveAll`. `RefreshToken` has `@Version` (V6), so suppose a refresh on another device runs
`consume()` on one of those tokens between the read and the save. Then `saveAll` throws
`ObjectOptimisticLockingFailureException`. `saveAll` is one transaction (SimpleJpaRepository),
so **none** of the revocations is stored. `changePassword` is not `@Transactional`, and the new
password hash was already saved on line 67. The result: the password is changed, no refresh
token is revoked, the user sees a 500 (`GlobalExceptionHandler` has no handler for this
exception), and the frontend never clears the cookies.

A second race on the same lines: a refresh or a login with the old password that issues a
new token *after* `findByUserId` gets a token that is never revoked. That token keeps an
attacker who stole the old password or refresh token signed in, which is the exact case
REQ-ACC-031 is meant to close.

The window is small, but this is the property the feature exists to provide.

Suggested fix: revoke with one bulk statement that does not depend on versions. For example,
use `@Modifying @Query("update RefreshToken t set t.revokedAt = :now where t.userId = :userId
and t.revokedAt is null")`, and make `changePassword` `@Transactional` so the password save
and the revocation commit together. To close the "issued just after" gap, have
`consume`/`issue` refuse tokens created before the user's last password change, or document
the gap in KNOWN_LIMITATIONS. There is no test for either race.

### 2. should-fix: a password change fails with a 500 if a login to the same account is saved during the bcrypt check
`auth-service/src/main/java/com/gameflix/auth/AccountSettingsService.java:59-68`

`changePassword` reads the `User` and then does two bcrypt operations at strength 12
(`matches` and `encode`, roughly 0.5 s together) before `userRepository.save(user)`. If any
login to the same account saves the row in that window, the `User` version moves on and the
save throws `ObjectOptimisticLockingFailureException`. That includes a wrong guess
(`recordFailure`) and a right password that clears the failure count. There is no handler
for it, so the user gets a 500. This is most likely exactly when a user wants to change the
password: while someone is guessing at the account. The run 05 code retries in this
situation (D-84); this path neither retries nor maps the exception to a clear answer.

Suggested fix: on the conflict, read the account again, apply `changePasswordHash` with the
hash already computed and save again (no second `matches` is needed, because the current
password was already verified). At minimum, map the exception to a 409 or 503 with a "try
again" message, and add a test.

### 3. should-fix: the password-change errors are not field-level, which SPEC-R2 8.4 requires
`web-frontend/src/main/resources/templates/account.html:51-52, 55-62`

SPEC-R2 8.4 says "Keep landmarks, labels and field-level errors on every new page", and
`register.html` shows the pattern (`is-invalid`, `aria-describedby="…-error"`,
`invalid-feedback` next to the field). The new Security form puts both messages in a
section-level `role="alert"` paragraph above the form. "Current password is incorrect" is not
tied to `#currentPassword`, and the length message is not tied to `#newPassword`. Neither
input gets `is-invalid` or `aria-invalid`, and the new password's `aria-describedby` points
only at the help text. A screen-reader user moving to the field does not hear the error.

### 4. nit: the 'invalid' message can be wrong
`account.html:52`, `AccountPageController.java:217-221`

Any 400 other than the current-password message is shown as "The new password must be 12 to
64 characters." That includes a current password made only of spaces (`@NotBlank` on
`currentPassword`), which passes the browser's `required`. The form also has no
`minlength="12" maxlength="64"` on `#newPassword`, so the browser cannot catch the length
before the request is sent.

### 5. nit: consent history in the database and in the audit log is incomplete
`User.java:256-260`, `AccountSettingsService.java:101-102`

Agreeing again overwrites `marketing_consent_at` and clears `marketing_consent_withdrawn_at`,
so the users table keeps only the latest cycle (D-86 documents this). The audit log is
therefore the only full history, but the account-page audit rows store only
`{"granted":…}`, not the policy version. The register path does store `policyVersion`.
Adding `policyVersion` to the grant row would make the audit log a complete consent record
(REQ-CMP-004 to 006).

### 6. nit: the PASSWORD_CHANGED audit role comes from the database, not the caller
`AccountSettingsService.java:76`

The contract says "role from the caller", and `setMarketingConsent` does take the JWT role,
but `changePassword` uses `user.getRole().name()`. The result is the same today. The two
audit paths are just inconsistent, and the code does not match the spec wording.

### 7. nit: the flow check "new password signs in" uses a weaker match than check_sign_in
`scripts/flow-check.sh:334-335`

`expect_status … "302" "$BASE/"` passes for any 302 whose target *contains*
`http://localhost:8081/` (for example `/login?error`). `check_sign_in` uses the exact
`^($BASE)?/$`. The next check (the account page shows the username) would catch a failure,
so this is cosmetic, but `expect_exact_status` or the same regex would be clearer.

### 8. nit: missing tests for the edge paths
- No test shows that a `SERVICE` token gets 403 on the two new PUTs. The rule is covered by the
  generic `anyRequest()` matcher, but no test pins it.
- `AccountSettingsPagesTest` does not cover a missing cookie (redirect to `/login`) or a 401
  from Auth on `/account/password` and `/account/marketing-consent`.

### 9. nit: KNOWN_LIMITATIONS does not mention access tokens surviving a password change
`docs/KNOWN_LIMITATIONS.md:47`

The row says an access token "still works for up to 15 minutes" after logout or a family
revocation. After a password change, other devices also keep working for up to 15 minutes
(the code comment at `AccountSettingsService.java:70-71` says so). The limitations table
should say it too.

No blockers. Findings 1 to 3 should be fixed or explicitly accepted (and logged) before
merging.

## Resolution (by the builder, after the review)
1. Fixed: `RefreshTokenRepository.revokeAllOfUser` — one `@Modifying` `UPDATE VERSIONED ...`
   statement in its own transaction (all tokens or none; the version bump makes a racing refresh
   lose and count as reuse). The remaining tiny window is in KNOWN_LIMITATIONS. Tests:
   `RefreshTokenServiceRevokeAllTest` (bulk call; see assumptions item 7) and
   `AuthApiTests.passwordChange_revokesLiveTokens_keepsEarlierRevocations` (real database).
2. Fixed: `AccountSettingsService.saveNewHash` retries on an optimistic-locking conflict;
   test `changePassword_afterParallelSave_retriesOnFreshCopy`.
3. Fixed: the two password errors are shown under their fields (`is-invalid`, `aria-describedby`).
4. Fixed: the "invalid" message covers both fields; the new-password input has minlength/maxlength.
5. Fixed: account-page consent audit rows include `policyVersion`. History beyond the last grant
   and withdrawal lives in the audit log (assumption 2).
6. Kept, recorded as assumption 8.
7. Fixed: exact match for "new password signs in".
8. Fixed: SERVICE token 403 on both PUTs; missing-cookie test for both frontend POSTs. (A 401 on
   the POSTs goes through the existing `ServiceErrorHandler`, already tested.)
9. Fixed: KNOWN_LIMITATIONS row on access tokens after a password change.
