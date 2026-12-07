# Spec: 06-refresh-tokens

SPEC-R2 sections 4.1 (`refresh_token`), 4.3, 8.1; REQ-SEC-003 to 006 (no `Secure`, D-49);
rule E-8. Every criterion traces to `idea.md`.

## Contract (names the tests use)

### auth-service (`com.gameflix.auth`)
| Type | Shape |
|---|---|
| Migration | `V5__refresh_token.sql`: table `refresh_token` (id, user_id → users.id, family_id VARCHAR(36), token_hash CHAR(64) UNIQUE, selected_profile_id BIGINT NULL, created_at, expires_at, used_at NULL, revoked_at NULL). |
| `RefreshToken` (`@Entity`) | Constructor `RefreshToken(Long userId, String familyId, String tokenHash, Long selectedProfileId, Instant createdAt, Instant expiresAt)`; getters `getId, getUserId, getFamilyId, getTokenHash, getSelectedProfileId, getCreatedAt, getExpiresAt, getUsedAt, getRevokedAt`; methods `markUsed(Instant)`, `revoke(Instant)`. |
| `RefreshTokenRepository extends JpaRepository<RefreshToken, Long>` | `Optional<RefreshToken> findByTokenHash(String tokenHash)`, `List<RefreshToken> findByFamilyId(String familyId)`. |
| `RefreshRejectedException` | `RuntimeException`; `GlobalExceptionHandler` answers 401 `{"message":"Please sign in again"}`. |
| `RefreshTokenService` | Constructor `RefreshTokenService(RefreshTokenRepository repository, Clock clock)` (lifetime 7 days, constant). `static String hash(String rawToken)` → SHA-256 as 64 lower-case hex characters. `IssuedRefreshToken issue(Long userId, String familyId, Long selectedProfileId)`: 32 random bytes as Base64URL without padding; stores only the hash; `familyId` null → a new random UUID; returns `IssuedRefreshToken(String token, Instant expiresAt)` (record, `expiresAt` = now + 7 days). `RefreshToken consume(String rawToken)`: null/blank/unknown, revoked or expired (`expiresAt` not after now) → `RefreshRejectedException`; already used → revokes every token of its family (`revoke(now)` on each not yet revoked, saved) and throws `RefreshRejectedException`; otherwise `markUsed(now)`, saves, returns it. `void revokeFamily(String rawToken)`: unknown/null → does nothing; else revokes every token of the family. |
| `TokenResponse` (dto record) | `TokenResponse(String accessToken, String tokenType, long expiresIn, String refreshToken, Instant refreshExpiresAt)` plus the existing 3-argument constructor (refresh fields null). |
| `TokenService` | Constructor `TokenService(JwtEncoder jwtEncoder, long ttlSeconds, String keyId, RefreshTokenService refreshTokenService)`. `createToken(User)` = access token + a refresh token in a **new** family. New `createToken(User user, String familyId, Long selectedProfileId)` = access token + a refresh token in that family. `issueServiceToken` unchanged. |
| `AuthService` | `TokenResponse refresh(String rawRefreshToken)`: `consume`, load the user by id (missing → `RefreshRejectedException`), return `tokenService.createToken(user, familyId, selectedProfileId)`. `void logout(String rawRefreshToken)` → `revokeFamily`. `login` unchanged (returns `tokenService.createToken(user)`). |
| `RefreshController` | `POST /api/v1/auth/refresh` body `dto.RefreshTokenRequest(String refreshToken)` → 200 `TokenResponse`; any problem → 401 `{"message":"Please sign in again"}`. `POST /api/v1/auth/logout` same body → 204 always. Both public in `SecurityConfig`. |

### web-frontend (`com.gameflix.web`)
| Type | Shape |
|---|---|
| `TokenCookie` | `ACCESS_COOKIE = "gf_token"` (Max-Age **840**), `REFRESH_COOKIE = "gf_refresh"` (Max-Age 604800); both HttpOnly, SameSite=Strict, Path=/, no Secure. `write(response, accessToken, refreshToken)` sets both; `clear(response)` deletes both (Max-Age 0, `gf_token` first); `read(request)` returns the access token (a token refreshed during this request, stored by `RefreshInterceptor`, takes precedence over the cookie); `readRefresh(request)`. (The old `COOKIE_NAME` constant may remain as an alias of `ACCESS_COOKIE`.) |
| `dto.TokenResult` | gains `refreshToken`, `refreshExpiresAt`. `AuthClient.login(email, password)` returns `TokenResult`; new `TokenResult refresh(String refreshToken)` and `void logout(String refreshToken)`. |
| `RefreshInterceptor implements HandlerInterceptor` (`@Component`) | Constructor `RefreshInterceptor(TokenCookie tokenCookie, AuthClient authClient)`. `preHandle`: when `gf_token` is missing and `gf_refresh` is present, calls `authClient.refresh`, writes both cookies and makes the new access token visible to `tokenCookie.read(request)` for the rest of this request; if the refresh fails (any `RestClientException`), clears both cookies and continues signed out. Always returns true. Registered for every page by a `WebConfig implements WebMvcConfigurer`. |
| Pages | Login writes both cookies; logout calls `authClient.logout(refresh)` (failures ignored) then clears both; a 401 from any service clears both and redirects to `/login?expired` (`ServiceErrorHandler`). |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Login returns the old fields plus `refreshToken` (43-character Base64URL) and `refreshExpiresAt` (now + 7 days); only the SHA-256 hash is stored. | Behavior 1 |
| AC-2 | Refresh with A → 200, new access token and new refresh token B in the same family; A marked used. | Behavior 2; Done when 2 |
| AC-3 | Replaying A → 401 `{"message":"Please sign in again"}` and the whole family is revoked, so B is refused too. | Behavior 3; Done when 2, 3 |
| AC-4 | Expired, unknown or revoked token → the same 401. | Behavior 4; Done when 2 |
| AC-5 | Logout with B → 204 and the family is revoked; an unknown token → 204. | Behavior 5; Done when 2 |
| AC-6 | Integration: login, refresh, replay the first token → 401, then the second → 401. | Done when 3 |
| AC-7 | Frontend: a page request with only `gf_refresh` ends with both cookies set and the page rendered. | Behavior 6; Done when 4 |
| AC-8 | Frontend: both cookies have HttpOnly, SameSite=Strict, Path=/, the right Max-Age, and no Secure; clear deletes both. | Behavior 6; Done when 5 |
| AC-9 | `flow-check.sh`: removing `gf_token` from the cookie jar and requesting `/account` still shows the account page. | Done when 6 |
| AC-10 | ADR-006 exists; `scripts/verify.sh` passes. | Constraints; Done when 1 |
