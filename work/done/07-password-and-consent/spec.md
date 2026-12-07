# Spec: 07-password-and-consent

SPEC-R2 sections 4.1 (consent columns), 4.3 (password change), 4.5 (marketing consent), 8.2
(register checkbox, account Security and Privacy sections); REQ-ACC-029, 031; REQ-DAT-016 to
019; REQ-CMP-004 to 006. Every criterion traces to `idea.md`.

## Contract (names the tests use)

### auth-service (`com.gameflix.auth`)
| Type | Shape |
|---|---|
| Migration | `V7__marketing_consent.sql` adds to `users`: `marketing_consent_at DATETIME(6) NULL`, `marketing_consent_policy_version VARCHAR(20) NULL`, `marketing_consent_withdrawn_at DATETIME(6) NULL`. |
| `User` | getters `getMarketingConsentAt()`, `getMarketingConsentPolicyVersion()`, `getMarketingConsentWithdrawnAt()`, `boolean hasMarketingConsent()` (consent given and not withdrawn since); methods `grantMarketingConsent(Instant when, String policyVersion)` (sets the time and version, clears the withdrawal), `withdrawMarketingConsent(Instant when)`, `changePasswordHash(String newHash)`. |
| `dto.RegisterRequest` | gains optional `Boolean marketingConsent` as a 5th component; the existing 4-argument constructor stays (consent null = false). |
| `dto.UserResponse` | gains `boolean marketingConsent` (after `region`); `GET /api/users/me` and the register response include it. Every existing field unchanged. |
| `AuthService.register` | `marketingConsent` TRUE → `grantMarketingConsent(now, "2026-12")` and an audit row `CONSENT_GRANTED` for the new user. |
| `RefreshTokenRepository` | gains `List<RefreshToken> findByUserId(Long userId)`. |
| `RefreshTokenService` | gains `void revokeAllForUser(Long userId)` (every not-yet-revoked token of the user). |
| `dto.ChangePasswordRequest(String currentPassword, String newPassword)` | `currentPassword` `@NotBlank`; `newPassword` `@NotBlank @Size(min = 12, max = 64)`. |
| `dto.MarketingConsentRequest(Boolean granted)` | `@NotNull`. |
| `dto.MarketingConsentResponse(boolean granted, Instant changedAt, String policyVersion)` | `changedAt` = the grant time, or the withdrawal time when withdrawn. |
| `CurrentPasswordIncorrectException` | → 400 `{"message":"Current password is incorrect"}`. |
| `AccountSettingsService` | Constructor `AccountSettingsService(UserRepository userRepository, PasswordEncoder passwordEncoder, RefreshTokenService refreshTokenService, AuditService auditService, Clock clock)`. `void changePassword(Long userId, String currentPassword, String newPassword)`: one `matches(current, storedHash)`; wrong → `CurrentPasswordIncorrectException`, nothing saved; right → `changePasswordHash(encode(new))`, save, `refreshTokenService.revokeAllForUser(userId)`, audit `PASSWORD_CHANGED` (actor the user, role from the caller, no secret in the map). `MarketingConsentResponse setMarketingConsent(Long userId, String actorRole, boolean granted)`: grant → `grantMarketingConsent(now, "2026-12")`, audit `CONSENT_GRANTED`; withdraw → `withdrawMarketingConsent(now)`, audit `CONSENT_WITHDRAWN`; saves; returns the response. A missing user → `RefreshRejectedException` is NOT used; throw `IllegalStateException` (tokens are only issued for existing users). |
| `AccountSettingsController` | `PUT /api/v1/users/me/password` (body `ChangePasswordRequest`) → 204; `PUT /api/v1/users/me/marketing-consent` (body `MarketingConsentRequest`) → 200 `MarketingConsentResponse`. Both need a USER or ADMIN token (user id from `sub`). Validation failures → 400 `{"message":"Invalid input","errors":{...}}`. |

### web-frontend (`com.gameflix.web`)
| Type | Shape |
|---|---|
| `AuthClient` | `register(username, email, password, region, boolean marketingConsent)` (sends `marketingConsent`); `changePassword(String token, String currentPassword, String newPassword)`; `setMarketingConsent(String token, boolean granted)`. |
| `dto.UserProfile` | gains `boolean marketingConsent`. |
| `AccountPageController` | `POST /register` takes `@RequestParam(defaultValue = "false") boolean marketingConsent` and passes it on. `POST /account/password` (`currentPassword`, `newPassword`): success → clear both cookies, `redirect:/login?passwordChanged`; 400 with message "Current password is incorrect" → `redirect:/account?passwordError=current`; other 400 → `redirect:/account?passwordError=invalid`. `POST /account/marketing-consent` (`granted` true/false) → `redirect:/account?consentSaved`. |
| Templates | `register.html`: an unchecked checkbox `name="marketingConsent" value="true"` labelled "Send me GameFlix news and offers", separate from the other fields. `account.html`: a "Security" section with the change-password form and its error text; a "Privacy" section with the consent state and a button to turn it on or off. `login.html`: a notice for `?passwordChanged`. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Password change with the right current password → 204; every refresh token of the user revoked; the new hash stored; audit `PASSWORD_CHANGED`. | Behavior 1, 3; Done when 2 |
| AC-2 | Wrong current password → 400 `{"message":"Current password is incorrect"}`, nothing changed; an 11-character new password → 400 validation with a `newPassword` error. | Behavior 2; Done when 2 |
| AC-3 | Integration: change the password, then refreshing with the old refresh token → 401, the old password no longer signs in, the new one does. | Behavior 1; Done when 3 |
| AC-4 | Register accepts `marketingConsent` (default false); true records the time and policy `2026-12`; `GET /api/users/me` shows `marketingConsent`. | Behavior 4, 6 |
| AC-5 | Consent granted then withdrawn stores both times; the responses are `{"granted":true,"changedAt":...,"policyVersion":"2026-12"}` then `granted` false; audit `CONSENT_GRANTED`, `CONSENT_WITHDRAWN`. | Behavior 5; Done when 2 |
| AC-6 | Frontend: the register form sends `marketingConsent` false unless ticked; a successful password change clears both cookies and redirects to `/login?passwordChanged`. | Behavior 1, 7; Done when 4 |
| AC-7 | `flow-check.sh` gains a consent toggle and a password change followed by a fresh sign-in with the new password. | Done when 5 |
| AC-8 | `V7__marketing_consent.sql` applied; `scripts/verify.sh` passes. | Done when 1 |
