# Walkthrough: changing the password and marketing consent (run 07)

SPEC-R2 sections 4.3, 4.5, 8.2; REQ-ACC-029, 031; REQ-DAT-016 to 019; REQ-CMP-004 to 006; D-86.

## Change the password (account page, Security)
| Step | File · method | What happens |
|---|---|---|
| 1 | `account.html` form → `AccountPageController.changePassword` | Reads the access token; `AuthClient.changePassword` → `PUT /api/v1/users/me/password`. |
| 2 | Auth `AccountSettingsController.changePassword` | `@Valid ChangePasswordRequest` (new password 12–64) → 400 "Invalid input" otherwise; user id from the token's `sub`. |
| 3 | `AccountSettingsService.changePassword` | One `matches(current, storedHash)`; wrong → `CurrentPasswordIncorrectException` → 400 "Current password is incorrect". Right → `User.changePasswordHash(encode(new))`, save, `RefreshTokenService.revokeAllForUser` (every device must sign in again), audit `PASSWORD_CHANGED` (no password or hash in it). 204. |
| 4 | `AccountPageController.changePassword` | Success → `TokenCookie.clear` → `/login?passwordChanged`. 400 → `/account?passwordError=current` or `invalid` (the page shows the text). |

## Marketing consent
| Step | File · method | What happens |
|---|---|---|
| 1 | `register.html` | Unticked "Send me GameFlix news and offers" box; `AccountPageController.register` sends `marketingConsent` (false unless ticked). |
| 2 | Auth `AuthService.register` | TRUE → `User.grantMarketingConsent(now, "2026-12")` before the insert, then audit `CONSENT_GRANTED`. |
| 3 | `account.html` Privacy button → `AccountPageController.setMarketingConsent` → `PUT /api/v1/users/me/marketing-consent` | `AccountSettingsService.setMarketingConsent`: grant (time + policy, withdrawal cleared) or withdraw (time; the earlier agreement stays as history); audit `CONSENT_GRANTED` / `CONSENT_WITHDRAWN`; 200 `{"granted","changedAt","policyVersion"}`. |
| 4 | `GET /api/users/me` | `UserResponse.marketingConsent` = agreed and not withdrawn since; the account page shows it. |

GameFlix sends no marketing at all, so a withdrawal takes effect at once (REQ-DAT-018, 019).
Tests: `AccountSettingsServiceTest`, `AuthApiTests`, `AccountSettingsPagesTest`; flow checks
`check_consent`, `check_password_change`.
