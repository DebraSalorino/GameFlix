# Refresh tokens

## Goal
Keep users signed in for seven days with rotating refresh tokens, and detect reuse
(REQ-SEC-003 to 006, without the `Secure` flag). SPEC-R2 sections 4.3 and 8.1.

## Who it is for
Signed-in users, who today are sent to the login page every 15 minutes.

## Behavior
- `POST /api/auth/login` returns its existing body plus `refreshToken` (opaque, 32 random
  bytes, Base64URL) and `refreshExpiresAt` (7 days ahead). Only the SHA-256 hash is stored.
- `POST /api/v1/auth/refresh` `{"refreshToken":"A"}` → 200 with a new access token and a new
  refresh token B in the same family; A is marked used.
- Reuse: sending A again → 401 `{"message":"Please sign in again"}` and every token in the
  family is revoked, so B is now refused too.
- Expired, unknown or revoked token → the same 401.
- `POST /api/v1/auth/logout` `{"refreshToken":"B"}` → 204 and the family is revoked; an unknown
  token is also 204.
- Frontend: cookies `gf_token` (Max-Age 840) and `gf_refresh` (Max-Age 604800), both HttpOnly,
  SameSite=Strict, Path=/. An interceptor refreshes when `gf_token` is missing and `gf_refresh`
  is present, sets both cookies and continues the request. A failed refresh clears both. A 401
  from a service clears both and redirects to `/login?expired`. Logout calls the logout
  endpoint, then clears both.

## Out of scope
Profile selection on the refresh token (run 09 adds the column's use). Password change (run
07). The `Secure` flag (D-49).

## Constraints
Table `refresh_token` as in SPEC-R2 section 4.1. All cookie code stays in `TokenCookie` plus
the one interceptor (E-8). The graded login response keeps every existing field. ADR-006
records the design.

## Depends on
02-flyway.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests cover: rotation, reuse revokes the family, expired token refused, logout
   revokes, unknown token on logout is 204.
3. An integration test logs in, refreshes, then replays the first token and gets 401, and the
   second token then also gets 401.
4. A frontend test proves a request with only `gf_refresh` ends with both cookies set and the
   page rendered.
5. A frontend test proves the cookie attributes of both cookies.
6. `flow-check.sh` gains: delete `gf_token` from the cookie jar, request `/account`, and still
   get the account page.
