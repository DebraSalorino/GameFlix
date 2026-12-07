# Plan: 07-password-and-consent

| Step | What | Files |
|---|---|---|
| 1 | `V7__marketing_consent.sql`; `User` consent fields and methods, `changePasswordHash`. | auth: migration, `User` |
| 2 | `RegisterRequest.marketingConsent` (+4-arg constructor), `UserResponse.marketingConsent`, `AuthService.register` grants and audits. | auth: 2 dtos, `AuthService` |
| 3 | `RefreshTokenRepository.findByUserId`, `RefreshTokenService.revokeAllForUser`; `AccountSettingsService`, `AccountSettingsController`, three dtos, `CurrentPasswordIncorrectException` + handler. | auth |
| 4 | Frontend: `AuthClient` (register with consent, changePassword, setMarketingConsent), `UserProfile.marketingConsent`, `AccountPageController` (register param, two POSTs), templates (register checkbox, account Security/Privacy, login notice). | web |
| 5 | `flow-check.sh`: consent toggle; password change then sign-in with the new password. Records. | script, records |
