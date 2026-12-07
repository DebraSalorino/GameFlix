# Walkthrough: account lockout (run 05)

SPEC-R2 section 4.2; REQ-ACC-023, 025; D-69, D-83. `POST /api/auth/login` and the legacy
`POST /login` share the same rules.

| Step | File · method | What happens |
|---|---|---|
| 1 | `AuthService.login` / `legacyLogin` | Looks the account up. Unknown: one bcrypt check against the dummy hash, `InvalidCredentialsException`; nothing counted. |
| 2 | `AuthService.checkPasswordWithLockout` | Reads "now" from the `Clock`. Runs **one** `passwordEncoder.matches` call, always (also while locked), so the expensive step costs the same on every path (a wrong password on an unlocked account also writes the count: a small timing difference, KNOWN_LIMITATIONS). |
| 3 | same | `lockedUntil` ahead → refused with the generic exception, not counted (D-83). |
| 4 | same | Right password → `User.clearFailedLogins()` (saved if anything changed) → token or legacy 200. |
| 5 | `AuthService.recordFailure` | Wrong password → new window (count 1) if there is none or it started more than `gameflix.lockout.window-minutes` (15) ago, else count + 1 → `User.recordFailedLogin`. Count reaches `gameflix.lockout.max-failures` (10) → `User.lockUntil(now + 30 min)` (count and window reset). |
| 6 | same | `userRepository.save`. `User.version` (`@Version`, V4) makes Hibernate refuse a save if a parallel login saved the account first; the account is then read again and the failure applied to the fresh copy (up to 3 tries), so every checked guess counts and a lock is never erased. Only after a successful save: `AuditService.record(system, "ACCOUNT_LOCKED", "USER", id, SUCCESS, null, {lockedUntil})`. Generic exception. |
| 7 | `GlobalExceptionHandler.handleInvalidCredentials` | 401 `{"message":"Invalid email or password"}` (legacy path: `"Invalid username or password"`), the same body as any failure (D-69). |

Columns: `users.failed_login_count`, `failed_login_window_start`, `locked_until`
(`V3__lockout.sql`). Tests: `LockoutTest`, `AuthApiTests` (10 wrong then right → 401).
