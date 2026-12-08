# Review: 24-account-deletion

Independent review of `git diff main...HEAD` (branch `run/24-account-deletion`) against spec.md,
idea.md, assumptions.md, SPEC-R2 3.5, 3.6, 4.1, 4.6, 8.2, 8.4, D-71, D-105, ADR-008 and
conventions. Reviewer ran `acceptance.sh` (43 passed, 0 failed) and a live probe with one throwaway
USER (`rv24x10437`, account 104; it is now ANONYMIZED). No other data was changed.

Live probe, in order (all with the user's own token, issued before the deletion):
1. Checkout without paying, then `POST /api/v1/users/me/deletion` → **409** "Cancel your
   subscription…", while `GET /subscriptions/current` → 404 "No active subscription".
2. Declined that checkout, deleted → 200 with code A.
3. Same old access token, deleted again → **200 with a different code B** (A no longer works).
4. Same old token: `POST /subscriptions/checkout` → 201, then `payment-confirmation PAID` → **ACTIVE**.
5. `demo-time-travel.sh rv24x10437 deletion-due` → the job anonymized account 104 within a minute.
   The database now holds `auth.users` 104 = `deleted-104`, ANONYMIZED, **and**
   `subscription.subscription` 41 = **ACTIVE**, period_end 2027-01-08 (it will renew).

## Findings

### 1. blocker: an account pending deletion can still subscribe, and is then anonymized with a live, renewing subscription
`AccountDeletionService.java:121-160` (no check after the request); Subscription's checkout
(`SubscriptionService.checkout`) knows nothing about account status.
The 409 rule (REQ-DAT-009, SPEC-R2 4.6: "only none, CANCELED or EXPIRED may proceed") is checked
only at request time. For up to 15 minutes afterwards the old access token can create and pay a
checkout (probe steps 4-5), and `anonymizeDue` never checks subscriptions again. The result is an
anonymized account with an ACTIVE subscription that the LifecycleJob keeps renewing, writing
invoices for a person who no longer exists and can never sign in to cancel. KNOWN_LIMITATIONS
records the 15-minute token only in general terms ("keeps working"); it does not record this
bypass. The smallest fix: in `anonymizeDue`, run the same blocking-status check (for example via an
internal SERVICE endpoint, or let Subscription's internal delete answer 409 when a blocking
subscription exists) and skip the account. At minimum, record it in KNOWN_LIMITATIONS and the
walkthrough.

### 2. blocker: registering the username `deleted-{id}` permanently blocks anonymization, for that account and every later one
`User.java:360` (`username = "deleted-" + id`); `dto/RegisterRequest.java:33` and
`dto/LegacyRegisterRequest.java:26` (pattern `^[A-Za-z0-9][A-Za-z0-9_-]{2,29}$` accepts
`deleted-12`); `AccountDeletionService.java:215-221`.
Anyone can register `deleted-12` (or `Deleted-12`: the collation is case-insensitive) before
account 12 is anonymized. Then `userRepository.save` inside `transactionTemplate` fails on
`uk_users_username` with `DataIntegrityViolationException`. The `catch` covers only
`DeletionUnavailableException`, so the exception leaves the `for` loop, and every account after it
in the list is skipped too. The next run fails the same way, so this repeats forever. The person's
email and username are never removed, which is a privacy failure under REQ-DAT-013. Each run also
calls both internal deletes again, adding a `USER_DATA_DELETED` audit row in Catalog and
Subscription every 60 seconds. There are two fixes, and both are cheap. Refuse the `deleted-` prefix
at registration, through the Pattern or a check. Also wrap each account's whole step 2 in a
`try/catch (RuntimeException)` that logs the account id and the error's class, then continues.
That second fix also covers an optimistic-lock conflict, for example a recovery racing the job at
the 14-day boundary or a second Auth instance. No test covers a non-`DeletionUnavailableException`
failure in the loop.

### 3. should-fix: a second deletion request with the old token silently replaces the recovery code the user was shown
`AccountDeletionService.java:121-160` does not check `user.getStatus() == ACTIVE`.
Probe step 3: the same token and password give 200 with a new code. The first code then stops
working, the 14-day clock restarts, and a second `DELETION_REQUESTED` audit row records
`{"status":"ACTIVE"}` as its before-state, which is false. A browser double-submit or a resent form
can do this. The web clears the cookie only after the first answer, so two quick POSTs both reach
Auth, and the user saves whichever code the page shows last. Fix: a non-ACTIVE account answers 409
(or 400) "This account is already being deleted". Test `requestDeletion_twice_givesDifferentCodes`
calls `user.restore()` in between, so it does not cover this case.

### 4. should-fix: an abandoned (unpaid) checkout blocks deletion with a message the user cannot act on
`AccountDeletionService.java:51` (`PENDING` in `BLOCKING_STATUSES`).
Probe step 1: the user sees "Cancel your subscription before deleting your account". But
`/subscriptions/current` returns 404, `account.html` shows "No plan yet" with no Cancel link, and
cancel accepts only ACTIVE. Nothing expires a PENDING checkout. The only way out is undocumented:
start a new checkout and press Decline. SPEC-R2 4.6 says "the **current** subscription", and 7.2
defines "current" without PENDING, so blocking on PENDING goes further than SPEC-R2. The idea.md
asks for it, and SPEC-R2 wins (CLAUDE.md priority 2). KNOWN_LIMITATIONS records the block itself,
but not that the user is told to do something impossible. Fix: drop PENDING from the blocking set,
or let the deletion delete the user's PENDING rows. Or, at least, give a PENDING checkout its own
message that tells the user what to do.

### 5. should-fix: the internal delete does not bind the path id to the SERVICE token's subject
`catalog-service/.../InternalUserDataController.java` and
`subscription-service/.../InternalUserDataController.java` (`deleteUserData(@PathVariable Long userId)`).
SPEC-R2 3.5 puts the user concerned in `sub`. The endpoint ignores it, so a 60-second SERVICE token
minted for user 5 can delete the favorites, history, sessions and overrides of any user. The check
costs one line: compare `userId` with the principal's id and answer 403 when they differ. That is
cheaper than the entries in ADR-008 and KNOWN_LIMITATIONS that record the gap. It also gives the
token's `sub` a purpose. Today `sub` is decorative.

### 6. nit: the job aborts the remaining accounts on any unexpected exception
`AccountDeletionService.java:211-219`: `tokenService.issueServiceToken` and the clients can throw
a runtime exception other than `DeletionUnavailableException`, for example `JwtEncodingException`
or a Jackson error. That exception also escapes the loop and stops the run, as in finding 2. The job
logs only the class name, so nobody can tell which account blocks the run. The fix in finding 2
covers this too.

### 7. nit: the "account deleted" page still renders the signed-in navigation
`AccountDeletionPageController.java:80` clears the cookies on the response, but `ServiceErrorHandler`'s
`@ModelAttribute` methods (`signedIn`, the admin check, the selected profile, the grace banner) read
the request's cookies before the controller method runs. So `account-deleted.html` shows the
Account, Favorites and History links and the profile name of an account that was just deleted.
Clicking any link leads to sign-in, so this is cosmetic. It is still confusing on camera. Set
`signedIn` to false in the model on that path.

### 8. nit: wrong passwords on the deletion form are not counted toward lockout
`AccountDeletionService.java:127-129`: someone holding a stolen access token can test passwords
here without limit for 15 minutes, because there is no failure count and no web rate limit (the
limiter covers only `/login` and `/register`). Change password already behaves the same way, and
the token holder can do much more anyway. Record it, or reuse the lockout counter.

### 9. nit: the clock comment in demo-time-travel.sh is hard-coded
`scripts/demo-time-travel.sh` says "every 60 seconds" for the AccountDeletionJob. The other actions
say "every GAMEFLIX_JOBS_INTERVAL_SECONDS", and the Auth job uses the same property.

## Checked and found sound
- Order of checks in `requestDeletion`: password first, then username, then the subscription
  check. If Subscription is unreachable, the answer is 503 before any write. If `endAllSessions`
  succeeds and the save then fails, the sessions are ended but the account stays ACTIVE, which does
  no harm. `revokeAllOfUser` (`@Modifying @Transactional`) joins the outer transaction, and so does
  the audit row.
- Sign-in refusal: login, legacy login (through `checkPasswordWithLockout`, after the one bcrypt
  check, not counted) and refresh (after `consume`) are all refused. Profile selection with a
  revoked refresh token is refused by `selectProfile`, because it checks `revokedAt`.
- Recovery: `MessageDigest.isEqual` on SHA-256 hex. Normalization ignores case, hyphens and spaces.
  Every failure gets the same message. The code has about 99 bits of entropy, so the missing rate
  limit is acceptable. Username lookup is case-insensitive through the collation. A PENDING account
  keeps its username and email, so nobody can re-register them until anonymization frees the email.
- Anonymization runs one `TransactionTemplate` per account and deletes profiles, refresh tokens and
  exports. Running it twice is safe, because an ANONYMIZED account is not selected again. Audit rows
  hold only status, region and similar fields (no email or username), and source IPs stay in the
  audit log as SPEC-R2 3.2 and 4.6 require. Subscriptions and invoices are kept.
- Internal endpoints: `/api/v1/internal/**` accepts only SERVICE; a USER token gets 403 and no
  token gets 401 (verified live). Only favorites and history (Catalog) and sessions and overrides
  (Subscription) are deleted.
- Web: no-store on all four handlers, labelled inputs with sensible `autocomplete`, Thymeleaf
  `th:text` and `th:value` escaping, a 503 falls through to the shared error page, a 401 goes to
  `/login?expired`, and SameSite=Strict covers CSRF (D-49).
- `demo-time-travel.sh deletion-due`: the username is checked by regex before it reaches SQL, the
  project-ownership check is unchanged, and the update is limited to `status='PENDING_DELETION'`.
- `check_account_deletion`: every step has a distinct signal (the sentence on the page, the code's
  regex, the login failure text, the 302 to `/login?recovered`, an exact 302 to `/`), so a false
  PASS is unlikely. It leaves the flow user signed in and ACTIVE for `check_sign_out`.
- Tests: no existing test was weakened, because the diff adds tests only. Missing cases: findings
  2, 3 and 6.
- Records: CHANGELOG, VERIFICATION, KNOWN_LIMITATIONS, ADR-008, the walkthrough and schema.sql are
  present and consistent. Finding 1 needs a line in KNOWN_LIMITATIONS if it is not fixed.

## Resolution

| # | Outcome |
|---|---|
| 1 | Fixed (D-107): `anonymizeDue` asks Subscription's new SERVICE-only `renewing-subscription` endpoint first; an account with an ACTIVE plan stays PENDING_DELETION until an administrator cancels it (KNOWN_LIMITATIONS, walkthrough). Tests `anonymizeDue_renewingSubscription_waits`, `InternalSubscriptionCheckControllerSecurityTest`. |
| 2 | Fixed (D-107): "deleted-" (any case) refused at both registrations (`register_deletedPrefix_isRefused`); every account's anonymization step is wrapped in its own try/catch (`anonymizeDue_oneAccountFails_othersContinue`). |
| 3 | Fixed: a non-ACTIVE account gets 409 "This account is already being deleted" (`requestDeletion_whilePending_is409AndKeepsTheCode`). |
| 4 | Fixed (D-106): PENDING does not block (SPEC-R2 4.6/7.2 outrank the idea); `requestDeletion_unpaidCheckout_isAllowed`. |
| 5 | Fixed: both internal deletes (and the new check) answer 403 when the path's user is not the token's subject; one test each. ADR-008 updated. |
| 6 | Fixed with 2. |
| 7 | Fixed: the deleted page renders the signed-out navigation. |
| 8 | Recorded in KNOWN_LIMITATIONS. |
| 9 | Fixed. |
