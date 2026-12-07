# Walkthrough: account lockout (run 05)

SPEC-R2 section 4.2; REQ-ACC-023, 025; D-69, D-83. `POST /api/auth/login` and the legacy
`POST /login` share the same rules.

| Step | File · method | What happens |
|---|---|---|
| 1 | `AuthService.login` / `legacyLogin` | Looks the account up. Unknown: one bcrypt check against the dummy hash, `InvalidCredentialsException`; nothing counted. |
| 2 | `AuthService.checkPasswordWithLockout` | Reads "now" from the `Clock`. Runs **one** `passwordEncoder.matches` call, always (also while locked), so timing reveals nothing. |
| 3 | same | `lockedUntil` ahead → refused with the generic exception, not counted (D-83). |
| 4 | same | Right password → `User.clearFailedLogins()` (saved if anything changed) → token or legacy 200. |
| 5 | same | Wrong password → new window (count 1) if there is none or it started more than `gameflix.lockout.window-minutes` (15) ago, else count + 1 → `User.recordFailedLogin`. |
| 6 | same | Count reaches `gameflix.lockout.max-failures` (10) → `User.lockUntil(now + 30 min)` (count and window reset) and `AuditService.record(system, "ACCOUNT_LOCKED", "USER", id, SUCCESS, null, {lockedUntil})`. User saved; generic exception. |
| 7 | `GlobalExceptionHandler.handleInvalidCredentials` | 401 `{"message":"Invalid email or password"}` (legacy path: `"Invalid username or password"`), the same body as any failure (D-69). |

Columns: `users.failed_login_count`, `failed_login_window_start`, `locked_until`
(`V3__lockout.sql`). Tests: `LockoutTest`, `AuthApiTests` (10 wrong then right → 401).
