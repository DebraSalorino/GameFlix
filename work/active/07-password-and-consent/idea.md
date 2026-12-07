# Change password and marketing consent

## Goal
Let a signed-in user change their password (REQ-ACC-029, 031) and grant or withdraw marketing
consent separately from everything else (REQ-DAT-016 to 019). SPEC-R2 sections 4.3 and 4.5.

## Who it is for
Signed-in users, on the account page's Security and Privacy sections.

## Behavior
- `PUT /api/v1/users/me/password` `{"currentPassword":"correct-horse-battery-1",
  "newPassword":"new-horse-battery-22"}` → 204. Every refresh token of the user is revoked; the
  frontend clears both cookies and shows `/login?passwordChanged`. The old password no longer
  signs in; the new one does.
- Wrong current password → 400 `{"message":"Current password is incorrect"}`. New password of
  11 characters → 400 validation with the field error.
- Audit row `PASSWORD_CHANGED`.
- `POST /api/auth/register` accepts optional `marketingConsent` (default false).
- `PUT /api/v1/users/me/marketing-consent` `{"granted":true}` → 200
  `{"granted":true,"changedAt":"...","policyVersion":"2026-12"}`. `{"granted":false}` records
  the withdrawal time and returns `granted` false. Audit rows `CONSENT_GRANTED`,
  `CONSENT_WITHDRAWN`.
- `GET /api/users/me` adds `marketingConsent`.
- Pages: the register form has an unchecked "Send me GameFlix news and offers" checkbox; the
  account page has a Security section (change password form) and a consent switch under
  Privacy.

## Out of scope
Password reset by email. The password-change email. Sending any marketing email (none is
ever sent; say so in the class comment).

## Constraints
New password 12 to 64 characters, hashed as today. Consent columns as in SPEC-R2 section 4.1.

## Depends on
03-audit-and-correlation, 06-refresh-tokens.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests: password change revokes all refresh tokens; wrong current password refused;
   consent granted then withdrawn stores both times.
3. An integration test changes the password, then fails to refresh with the old refresh token
   and signs in with the new password.
4. A frontend test proves the register form sends `marketingConsent` false unless ticked.
5. `flow-check.sh` gains a consent toggle and a password change followed by a fresh sign-in.
