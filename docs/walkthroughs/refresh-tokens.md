# Walkthrough: staying signed in with refresh tokens (run 06)

SPEC-R2 sections 4.3 and 8.1; REQ-SEC-003 to 006; ADR-006; D-85.

## 1. Sign in (frontend `POST /login` → Auth `POST /api/auth/login`)
| Step | File · method | What happens |
|---|---|---|
| 1 | `AuthService.login` | Password and lockout checks (run 05), then `tokenService.createToken(user)`. |
| 2 | `TokenService.createToken(user, null, null)` | Signs the access token, then `RefreshTokenService.issue(userId, null, null)`: new family UUID, 32 random bytes as Base64URL (43 chars), row with the SHA-256 hash only, expiry now + 7 days. |
| 3 | `AccountPageController.login` → `TokenCookie.write` | `gf_token` (Max-Age 840) and `gf_refresh` (7 days), both HttpOnly, SameSite=Strict, Path=/. |

## 2. Fourteen minutes later: any page
| Step | File · method | What happens |
|---|---|---|
| 1 | `RefreshInterceptor.preHandle` (registered by `WebConfig`) | `gf_token` is gone, `gf_refresh` is there → `AuthClient.refresh`. |
| 2 | Auth `RefreshController.refresh` → `AuthService.refresh` → `RefreshTokenService.consume` | Finds the row by hash. Revoked or expired → `RefreshRejectedException`. **Already used → revokes the whole family** and rejects. Otherwise marks it used. |
| 3 | `TokenService.createToken(user, familyId, selectedProfileId)` | New access token and new refresh token in the same family. |
| 4 | `TokenCookie.write` + `useForThisRequest` | Both cookies replaced; this same request already uses the new access token (`TokenCookie.read` checks the request attribute first). |
| 5 | failure | Any refusal (401 "Please sign in again") or error → `TokenCookie.clear` (both cookies); the page renders signed out. |

## 3. Sign out (frontend `POST /logout`)
`AccountPageController.logout` → `AuthClient.logout(refresh)` → Auth `RefreshController.logout`
→ `RefreshTokenService.revokeFamily` (always 204) → `TokenCookie.clear`. An unreachable Auth does
not stop the cookies being cleared.

Tests: `RefreshTokenServiceTest`, `AuthApiTests` (rotation, replay revokes the family, logout),
`RefreshInterceptorTest`, `RefreshFlowWebTest`; flow check `check_refresh`.
