# Review: 06-refresh-tokens

Reviewer: independent code review (Claude Code), 2026-12-07
Scope: `git diff main...HEAD` on `run/06-refresh-tokens`, checked against `spec.md` (contract and
AC-1 to AC-10), `idea.md`, `assumptions.md`, SPEC-R2 4.1, 4.3 and 8.1, `docs/architecture.md` and
`docs/conventions.md`.

What I ran:
- `acceptance.sh`: 13 passed, 0 failed, 0 skipped.
- `auth-service ./mvnw -q test` (with env) exit 0.
- `web-frontend ./mvnw -q test` exit 0.
- Read-only curl against Auth on :8080 to send refresh and logout requests with an empty body,
  `{}` and invalid JSON. No token values were printed.

Result: **no blockers. Three should-fix findings and four nits.**

## Findings

### 1. should-fix: two refreshes of the same token at the same moment can both succeed, and this is not documented
`auth-service/src/main/java/com/gameflix/auth/RefreshTokenService.java:113-142` (`consume`)

`consume` reads the row (`findByTokenHash`), checks `usedAt == null` in Java, then calls
`markUsed(now)` and `save`. Nothing locks the row: there is no transaction, no `@Version` and no
conditional UPDATE. When two requests with token A overlap, both can see `usedAt == null`, both
save, and both return a row. `AuthService.refresh` then issues two valid refresh tokens, B1 and B2,
in the same family. Neither side is ever detected as reuse, because each later presents its own
unused token. If the two callers are an attacker and the victim, REQ-SEC-005 is quietly defeated:
the stolen copy gets its own live branch of the family for 7 days.

ADR-006 (line 32) and `KNOWN_LIMITATIONS.md` (line 48) only describe the opposite, harmless
outcome ("can look like reuse and sign the user out"). The outcome where both succeed is recorded
nowhere, and there is no `TECH_DEBT` entry. Run 05 fixed the same kind of race with `@Version`
(D-84), so this is inconsistent with that precedent.

Fix (pick one):
- A repository method
  `@Modifying @Query("update RefreshToken t set t.usedAt = :now where t.id = :id and t.usedAt is null")`
  that returns the row count. A count of 0 is treated as reuse.
- Add `@Version` to `RefreshToken`, which needs a `version` column in V5 while it is still
  unreleased. An `OptimisticLockingFailureException` is then treated as reuse.

At minimum, document the outcome where both succeed in ADR-006 and `TECH_DEBT.md`.

### 2. should-fix: the frontend "Pages" contract has no tests (login, logout, Auth unreachable on logout)
`web-frontend/src/main/java/com/gameflix/web/AccountPageController.java:107` (login), `:139` (logout)

The spec's "Pages" row says:
- login writes both cookies;
- logout calls `authClient.logout(refresh)`, ignores failures, then clears both cookies.

No frontend test covers any of this:
- `grep -l logout web-frontend/src/test` finds nothing.
- Nothing proves that login sets `gf_refresh`.
- Nothing proves that logout still clears both cookies when `authClient.logout` throws
  `ResourceAccessException` (assumption 4).

`flow-check` `check_sign_out` covers only the success path, and only end to end. Run 07 will
reuse the logout path, so it should have a test now.

On the Auth side, `AuthService.refresh` has no unit test either. Two things are unproven: the
"user no longer exists → `RefreshRejectedException`" branch, and that it passes `familyId` and
`selectedProfileId` through to `createToken`. Run 09's gate ("keeps profileId through a refresh")
depends on the second one.

### 3. should-fix: a missing or malformed body gives 400, not the contracted 401 or 204
`auth-service/src/main/java/com/gameflix/auth/RefreshController.java:39, :50`;
`auth-service/src/main/java/com/gameflix/auth/dto/RefreshTokenRequest.java:11`

Measured against the running Auth service:

| Request | Answer |
|---|---|
| `POST /api/v1/auth/logout` with an empty body | 400 `{"message":"Invalid input"}` |
| `POST /api/v1/auth/logout` with invalid JSON | 400 `{"message":"Invalid input"}` |
| `POST /api/v1/auth/refresh` with an empty body | 400 `{"message":"Invalid input"}` |
| `POST /api/v1/auth/refresh` with invalid JSON | 400 `{"message":"Invalid input"}` |
| either endpoint with `{}` | correct: 401 for refresh, 204 for logout |

SPEC-R2 4.3 says logout returns "204 always" and refresh returns "401 … for anything else".
The `RefreshTokenRequest` Javadoc also states that a missing token is "never a 400", which is
only true when the field is missing, not the body.

The frontend always sends a body, so users never see this, but it is a contract deviation that
Debra could be asked about on camera. Fix: use `@RequestBody(required = false)` and treat a null
request as a null token. A malformed body would still be 400; either accept that and narrow the
Javadoc, or handle `HttpMessageNotReadableException` for these two paths.

### 4. nit: a failed refresh is retried during the error-page dispatch
`web-frontend/src/main/java/com/gameflix/web/WebConfig.java:34`;
`web-frontend/src/main/java/com/gameflix/web/RefreshInterceptor.java:52-65`

The interceptor is registered for every path, including `/error`. Spring MVC interceptors also
run on the ERROR dispatch and on the static-resource handler.

- After a successful refresh this is harmless: the request attribute makes `read()` non-null, so
  there is no second refresh.
- After a failed refresh, `clear(response)` does not remove `gf_refresh` from the incoming
  request. If the page then errors (for example a 404 on an unknown path), the `/error` dispatch
  calls `authClient.refresh` a second time with the same token.
  - If the refusal was a 401, the second call is only wasted work.
  - If Auth is unreachable or slow, the user waits for the connection timeout twice.

There is no infinite loop: each dispatch makes at most one call, and the 302 to
`/login?expired` arrives with both cookies already deleted.

Fix: set a request attribute such as "refresh attempted" in the `catch` and check it first, or
use `excludePathPatterns("/error")`.

### 5. nit: marking the token used and issuing its successor are not atomic
`auth-service/src/main/java/com/gameflix/auth/AuthService.java:333-342`

`consume` commits `used_at` in its own repository transaction. `findById` and
`TokenService.createToken` (signing plus `issue`, which saves) run afterwards. If anything fails
in between, the client gets a 5xx and A is already marked used. Examples: a database blip, or a
user row that was removed. The browser keeps A in `gf_refresh` until the interceptor clears it on
that 5xx. Any other tab or client that still holds A then triggers reuse detection and revokes
the family. Low probability. Worth one line in ADR-006 or `TECH_DEBT.md`; don't add
`@Transactional`. `AuthService` is deliberately non-transactional (SPEC.md section 3). A
transaction around `consume` would also roll back the family revocation, because the method
throws right after revoking.

### 6. nit: the refresh_token table grows forever, with no TECH_DEBT entry
Every login and every refresh inserts a row. Used, revoked and expired rows are never deleted.
SPEC-R2 asks for no cleanup job, but `conventions.md` / CLAUDE.md ask for each shortcut to be in
`docs/TECH_DEBT.md`. That file was not touched in this run, and neither this nor finding 1 is
recorded there.

### 7. nit: two time sources
`TokenService.createToken` stamps the access token with `Instant.now()`.
`RefreshTokenService` uses the injected `Clock`. As a result, `refreshExpiresAt` and the JWT's
`iat` come from different clocks. This is harmless in production, but a test with a fixed
`Clock` cannot check how the two expiries relate.

## Checked and found correct
- **Randomness and hash:** `SecureRandom`, 32 bytes, Base64URL without padding (43
  characters). Only `SHA-256` lower-case hex is stored. The live acceptance run confirms that no
  row holds the raw token.
- **Expiry boundary:** `!expiresAt.isAfter(now)` rejects at the exact expiry, as the contract
  says, and there is an edge-case test for it.
- **Order of checks:** revoked or expired is checked before used. A replayed token that has
  already been revoked just gets a 401.
- **Reuse detection:** reuse revokes every token in the family that is not already revoked, and
  `saveAll` persists it. Because `AuthService` is not `@Transactional`, the
  `RefreshRejectedException` thrown afterwards does not roll the revocation back. The integration
  test proves B is refused after A is replayed.
- **Graded login is unchanged:** `POST /api/auth/login` still returns `accessToken`, `tokenType`
  (Bearer) and `expiresIn` (900), and adds the two new fields. `AuthService.login` still returns
  `tokenService.createToken(user)`.
- **Legacy and service tokens untouched:** the legacy `/login` returns no token and is not
  touched. `issueServiceToken` is unchanged.
- **Security rules:** only `POST` on `/api/v1/auth/refresh` and `/api/v1/auth/logout` is
  `permitAll`, and each carries a `// SECURITY:` comment. Every refusal gets the single generic
  401 message.
- **Cookies:**
  - `gf_token` has Max-Age 840 and `gf_refresh` 604800. Both are HttpOnly, SameSite=Strict and
    Path=/, with no Secure flag.
  - `clear` deletes `gf_token` first, then `gf_refresh`.
  - Token values are Base64URL, so they are safe inside a cookie.
- **Signed-in state after a refresh:**
  - The request-attribute override makes `read()`, and therefore the `signedIn` model attribute
    and every controller, see the refreshed token in the same request.
  - `RefreshFlowWebTest` proves this ("Sign out" rendered).
  - After a failed refresh, `signedIn` is false.
- **Logout when only `gf_refresh` is left:** the interceptor rotates A to B first. Logout then
  revokes the family by A, which also kills B. This is correct.
- **401 handler:** it clears both cookies through `TokenCookie.clear`, and the test now asserts
  both headers and their order.
- **Auth unreachable during a refresh:** both cookies are cleared. This is deliberate and
  recorded (assumption 3, D-85, the literal reading of SPEC-R2 8.1). There is no loop: one call
  per dispatch.
- **Changed tests are not weakened:**
  - 900 to 840 in `ServiceErrorHandlerTest` is required by SPEC-R2 8.1, and the test now asserts
    more than before (both cookies and no Secure flag).
  - `AuthApiTests @BeforeEach` only deletes `refresh_token` rows before users, because of the
    foreign key.
  - `AuthServiceTest`, `LockoutTest` and `TokenServiceTest` only gained a mock in the constructor.
    No existing assertion was removed.
- **flow-check:** `check_refresh` is additive. It runs before `check_errors` and
  `check_sign_out`, which still exercise the refreshed session, and `check_sign_out`'s "Sign in"
  check would catch a `gf_refresh` that survived logout.
- **Migration:** `V5__refresh_token.sql` matches the entity (CHAR(64) unique hash,
  `varchar(36)` family, `datetime(6)`, foreign key to `users`). Auth runs healthy with
  `ddl-auto=validate` and Flyway v5 applied. `schema.sql` is updated.
- **Records:** present and consistent:
  - ADR-006, the ADR-003 update and the ADR index;
  - `docs/walkthroughs/refresh-tokens.md`;
  - the `KNOWN_LIMITATIONS` row moved from deferred to limits;
  - `VERIFICATION` rows, the `CHANGELOG` line, D-85 marked "Pending review";
  - `schema.sql` and the backlog.
  The only gap is `TECH_DEBT` (findings 1 and 6).
- **Conventions:** the new classes and methods have Javadoc with where-it-sits and spec items,
  step comments, `// SECURITY:` markers and one-line annotation explanations. The tests have
  rule / sends / expects comments.

## Resolution (by the builder, after the review)
1. Fixed: `refresh_token.version` (`V6__refresh_token_version.sql`, `@Version`); a save that loses
   to a parallel use of the same token revokes the family and is rejected. Test
   `RefreshEdgeCasesTest.sameTokenUsedAtTheSameMoment_isTreatedAsReuse`; ADR-006 updated.
2. Fixed: `AccountPageControllerTest` (login sets both cookies; logout calls Auth and clears both
   even when Auth is down); `RefreshEdgeCasesTest` (family and profile passed on; deleted account
   rejected).
3. Fixed: empty body → `@RequestBody(required = false)`; broken JSON → the handler answers 401 for
   refresh and 204 for logout. `AuthApiTests.refreshAndLogout_withEmptyOrBrokenBody_keepTheirContract`.
4. Fixed: the interceptor is not registered for `/error`.
5–7. Recorded as TD-14 (two-step rotation), TD-15 (table never shrinks), TD-16 (two time sources).
