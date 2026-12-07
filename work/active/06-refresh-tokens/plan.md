# Plan: 06-refresh-tokens

| Step | What | Files |
|---|---|---|
| 1 | `V5__refresh_token.sql`; `RefreshToken` entity; `RefreshTokenRepository`; `RefreshRejectedException` + handler (401 "Please sign in again"). | auth: migration, 3 classes, `GlobalExceptionHandler` |
| 2 | `RefreshTokenService` (issue, consume with reuse detection, revokeFamily, hash). | auth: 1 class |
| 3 | `TokenResponse` gains the two refresh fields; `TokenService` issues the refresh token (new family, or the given family); `AuthService.refresh/logout`; `RefreshController`; security permits the two paths. | auth: dto, `TokenService`, `AuthService`, new controller, `SecurityConfig`, `dto.RefreshTokenRequest` |
| 4 | Frontend: `TokenCookie` two cookies (840 s / 7 days); `TokenResult` fields; `AuthClient.login/refresh/logout`; `RefreshInterceptor` + `WebConfig`; login, logout and 401 handler use both cookies. | web: `TokenCookie`, `AuthClient`, `dto/TokenResult`, 2 new classes, `AccountPageController`, `ServiceErrorHandler` |
| 5 | `flow-check.sh`: drop `gf_token` from the jar, `/account` still works. ADR-006. Records. | script, `docs/adr/ADR-006-refresh-tokens.md`, records |
