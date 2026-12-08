# Walkthrough: account deletion, recovery and anonymization (run 24)

SPEC-R2 4.6, 3.5, 3.6; REQ-DAT-008 to 010, 012 to 015; D-71 (ADR-008), D-105.

## Deleting
| Step | File · method | What happens |
|---|---|---|
| 1 | web `account.html` → `/account/delete` (`AccountDeletionPageController.deleteForm`) | The page says what happens; the user types the password and the username. |
| 2 | `AccountDeletionPageController.delete` → `AuthClient.requestDeletion` | On success the sign-in cookies are cleared and `account-deleted.html` shows the code once. |
| 3 | Auth `AccountDeletionService.requestDeletion` | Password (400), username (400); Subscription's export lists every subscription: ACTIVE, GRACE, PAST_DUE or PENDING → 409; unreachable → 503, nothing changed. Then `endAllSessions`, `User.requestDeletion(now, hash)`, `revokeAllForUser`, audit `DELETION_REQUESTED`. |
| 4 | `AuthService.checkPasswordWithLockout`, `AuthService.refresh` | A non-ACTIVE account gets the generic 401 after the same bcrypt check. An access token already issued works until it expires (at most 15 minutes, KNOWN_LIMITATIONS). |

## Recovering
`/account/recover` (linked from the sign-in page) → `AccountDeletionService.recover`: the account
must be PENDING_DELETION, inside 14 days, and the code's hash must match (case and hyphens ignored,
constant-time comparison). Anything else is the same 400. `User.restore()`; audit
`DELETION_RECOVERED`; the sign-in page then says "Your account has been restored."

## Anonymizing
`AccountDeletionJob.run` → `anonymizeDue(now)`: for each account pending 14 days or more, a 60-second
SERVICE token (`TokenService.issueServiceToken`); `SubscriptionClient.hasRenewingSubscription` (an
account that bought a plan with its old token waits until an administrator cancels it); then
`CatalogClient.deleteUserData` (favorites,
play history) and `SubscriptionClient.deleteUserData` (sessions, overrides). Only if both succeed,
one transaction deletes profiles, refresh tokens and exports and calls `User.anonymize` (username
`deleted-{id}`, email null, unusable hash, consent cleared, ANONYMIZED); audit `ACCOUNT_ANONYMIZED`.
If anything fails for one account, it stays pending and is tried on the next run; the other
accounts still run. The internal endpoints refuse a SERVICE token minted for another user (403).
Registration refuses usernames starting with "deleted-", which are kept for anonymized accounts. Subscriptions, invoices and
audit rows stay (REQ-DAT-015). Demo: `scripts/demo-time-travel.sh <username> deletion-due`.

Tests: `AccountDeletionServiceTest`, `DeletedAccountLoginTest`, `AccountDeletionApiTests` (real
database), `SubscriptionClientDeletionTest`, `CatalogClientDeletionTest`, both modules'
`UserDataServiceTest` and `InternalUserDataControllerSecurityTest`, `AccountDeletionPagesWebTest`;
flow check `check_account_deletion`.
