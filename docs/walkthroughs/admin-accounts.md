# Walkthrough: administrator accounts and overrides (run 21)

SPEC-R2 4.7, 7.9, 8.3; REQ-ADM-004 to 006, 017 to 023; rule E-7; D-102.

## Finding an account and opening its page
| Step | File · method | What happens |
|---|---|---|
| 1 | web `AdminInterceptor.preHandle` | Not ADMIN → the 404 page (run 20). |
| 2 | `AdminAccountPageController.accounts` → `AuthClient.adminSearchAccounts` | Auth `AdminAccountController.search` → `AdminAccountService.search`: under 2 characters → 400 (shown under the field); else `findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc`. Status LOCKED or ACTIVE comes from `lockedUntil`. |
| 3 | `AdminAccountPageController.account` | Asks Auth for the account, then Subscription for `adminAccountView`. If Subscription cannot be reached, `view` is null and the page shows "Subscription details are not available right now." under Auth's data. The services never call each other for this. |
| 4 | Subscription `AdminSubscriptionService.getAccountView` | Calls the user-facing methods (`getCurrentSubscription`, `listInvoices`, `listActiveSessions`) as if the account were the caller; a 404 "No active subscription" becomes `null`. Adds the overrides, newest first. |

## Changing things
- **Region:** `AdminAccountService.changeRegion` stores it and audits `ACCOUNT_REGION_CHANGED`. Tokens
  already issued keep the old region; `TokenService` reads the stored user at the next sign-in or refresh.
- **Unlock:** `User.unlock()` clears the lock, the count and the window; audit `ACCOUNT_UNLOCKED`.
- **Cancel:** `AdminSubscriptionService.cancel` calls `SubscriptionService.cancel` for the account
  (only ACTIVE, else 409) and audits `SUBSCRIPTION_CANCELED`. The page needs a ticked box first.
- **Override:** the form's expiry (UTC) becomes an `Instant`; `createOverride` refuses one that is
  not after the clock's now (400), saves it with the administrator as `createdBy`, and audits
  `OVERRIDE_CREATED`. `EntitlementService` (run 19) then lets the user play that game until it expires.
- **No payment edits:** `PUT .../subscription` answers 405 and changes nothing (REQ-ADM-023).

Every change and its audit row are in one transaction (`@Transactional`).

Tests: `AdminAccountServiceTest`, `AdminAccountControllerSecurityTest`, `AdminSubscriptionServiceTest`,
`AdminSubscriptionControllerSecurityTest`, `AdminAccountPagesWebTest`; flow check `check_admin_override`.
