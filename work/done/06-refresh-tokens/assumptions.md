# Assumptions: 06-refresh-tokens

1. **Existing test fixtures updated, no assertion changed.** spec.md did not fix `AuthService`'s
   constructor; it gained a `RefreshTokenService` parameter, so `AuthServiceTest` and
   `LockoutTest` construct it with an extra Mockito mock. `ServiceErrorHandlerTest` expects
   Max-Age 840 instead of 900 because SPEC-R2 8.1 changes the cookie (the acceptance-test writer
   made that change, with a comment). (D-85)
2. **`TokenService` issues the refresh token** with the access token (new family at login, the
   same family on refresh), so `AuthService.login` stays unchanged and still returns exactly what
   `TokenService.createToken` returns. (D-85)
3. **A refresh that fails for any reason, including Auth being unreachable**, clears both cookies
   (SPEC-R2 8.1 says "if the refresh fails"); the user signs in again. (D-85)
4. **Logout ignores an unreachable Auth Service** and still clears the cookies.
5. **Lockout does not apply to refresh**: SPEC-R2 4.2 refuses password logins only.
