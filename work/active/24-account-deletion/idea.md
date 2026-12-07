# Account deletion

## Goal
Let an account holder delete their account, recover it within 14 days, and have it anonymized
afterwards (REQ-DAT-008 to 010, 012 to 015). SPEC-R2 section 4.6.

## Who it is for
Any account holder.

## Behavior
For `debra_s` (account 12):
- `POST /api/v1/users/me/deletion` `{"password":"correct-horse-battery-1",
  "confirmUsername":"debra_s"}` with no subscription, or one that is CANCELED or EXPIRED →
  status `PENDING_DELETION`, all refresh tokens revoked, Subscription asked to end all the
  user's sessions (`DELETE /api/v1/sessions`), and 200
  `{"recoveryCode":"<shown once>","recoverableUntil":"<14 days ahead>"}`. Only the code's hash
  is stored. Audit `DELETION_REQUESTED`.
- Sign-in is then refused with the generic 401.
- `POST /api/v1/account-recovery` `{"username":"debra_s","recoveryCode":"<code>"}` within 14
  days → 200 `{"message":"Your account has been restored. Sign in to continue."}`; sign-in
  works again. Audit `DELETION_RECOVERED`.
- After 14 days `AccountDeletionJob` → `AccountService.anonymizeDue(now)`: calls
  `DELETE /api/v1/internal/users/12/data` on Catalog (favorites, history) and Subscription
  (sessions, overrides) with a service token; only when both succeed: username `deleted-12`,
  email null, an unusable password hash, profiles, refresh tokens and exports deleted, consent
  cleared, status `ANONYMIZED`. Invoices, subscriptions and audit rows remain. Audit
  `ACCOUNT_ANONYMIZED`.
- Failure cases: wrong password → 400 `{"message":"Password is incorrect"}`; wrong username
  → 400; an ACTIVE, GRACE, PAST_DUE or PENDING subscription → 409
  `{"message":"Cancel your subscription before deleting your account"}`; Subscription
  unreachable → 503 and nothing changes; a wrong or late recovery code → 400
  `{"message":"That recovery code is not valid"}`; one service failing during anonymization
  → the account stays `PENDING_DELETION` and is retried next time.
- Pages: `/account/delete` (password and username, with a plain statement of what happens),
  then the recovery code shown once with "Save this code. It is the only way to restore your
  account within 14 days."; `/account/recover`, linked from the login page.
- `scripts/demo-time-travel.sh <username> deletion-due` sets `deletion_requested_at` to 15
  days ago.

## Out of scope
The emailed confirmation and recovery links (D-67). Administrator-initiated deletion.

## Constraints
Columns `status`, `deletion_requested_at`, `recovery_code_hash` on `users`. The internal
endpoints accept only role SERVICE (run 04). `gameflix.deletion.recovery-days` (14). An
access token issued before deletion works until it expires (at most 15 minutes): record this
in `KNOWN_LIMITATIONS.md`. ADR-008 records service tokens.

## Depends on
04-key-ids-and-service-token, 18-sessions-and-heartbeat, 23-data-export.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests in Auth: each failure case; recovery inside and outside 14 days;
   anonymization only when both services succeed; anonymized fields.
3. Tests in Catalog and Subscription: the internal delete removes only that user's rows,
   keeps invoices, and is 403 for USER and ADMIN tokens.
4. An integration test: delete, sign-in refused, recover, sign-in works.
5. A test proves a subscription in each blocking status gives the 409.
6. `flow-check.sh` gains: cancel the plan, delete the account, sign-in fails, recover with
   the code, sign-in works.
