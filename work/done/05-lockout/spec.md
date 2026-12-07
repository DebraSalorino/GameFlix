# Spec: 05-lockout

SPEC-R2 section 4.2; REQ-ACC-023, 025; D-69. Every criterion traces to `idea.md`.

## Contract (names the tests use)

| Where | Shape |
|---|---|
| Migration | `auth-service/src/main/resources/db/migration/V3__lockout.sql` adds to `users`: `failed_login_count INT NOT NULL DEFAULT 0`, `failed_login_window_start DATETIME(6) NULL`, `locked_until DATETIME(6) NULL`. `schema.sql` regenerated. |
| `User` | New getters `int getFailedLoginCount()`, `Instant getFailedLoginWindowStart()`, `Instant getLockedUntil()` (a new user has 0, null, null). State changes are made by `AuthService` through `User` methods; tests observe them only through the getters and through `login`/`legacyLogin` results. |
| `AuthService` | Constructor `AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, TokenService tokenService, AuditService auditService, Clock clock, int maxFailures, int windowMinutes, int lockMinutes)`; the three ints come from `gameflix.lockout.max-failures` (10), `gameflix.lockout.window-minutes` (15), `gameflix.lockout.minutes` (30). `login` and `legacyLogin` share these rules, with "now" = `clock.instant()`: |
| | 1. Unknown account (or missing username in legacy): one `matches` against the dummy hash, `InvalidCredentialsException`, nothing counted or saved. |
| | 2. Known account: exactly **one** `passwordEncoder.matches(password, storedHash)` call, always, also while locked. |
| | 3. Locked (`lockedUntil` after now): `InvalidCredentialsException` even with the right password; the count is not changed. |
| | 4. Not locked, right password: the failure count and window are cleared (and the user saved if they changed); success (token / legacy 200). |
| | 5. Not locked, wrong password: if there is no window or the window started more than `windowMinutes` before now, a new window starts now with count 1; otherwise count + 1. When the count reaches `maxFailures`: `lockedUntil` = now + `lockMinutes`, count reset to 0, window cleared, and one audit row `auditService.record(AuditActor.system(), "ACCOUNT_LOCKED", "USER", "<user id>", AuditOutcome.SUCCESS, null, {"lockedUntil": "<instant>"})`. The user is saved (`userRepository.save`). Then `InvalidCredentialsException`. |
| | The HTTP bodies stay exactly as today: 401 `{"message":"Invalid email or password"}` on `/api/auth/login`, `{"message":"Invalid username or password"}` on the legacy `/login`. |

## Acceptance criteria

| # | Criterion | Traces to |
|---|---|---|
| AC-1 | 9 wrong passwords, then the right one → success, and the failure count is 0 afterwards. | Behavior 1; Done when 2 |
| AC-2 | 10 wrong passwords inside 15 minutes → locked; the right password one second later → `InvalidCredentialsException` (generic 401). | Behavior 2; Done when 2 |
| AC-3 | 31 minutes after the lock, the right password → success. | Behavior 3; Done when 2 |
| AC-4 | 9 failures, then a 10th failure 16 minutes after the first → a new window starting at the 10th with count 1; not locked. | Behavior 4; Done when 2 |
| AC-5 | The legacy `legacyLogin` applies the same rules (10 wrong → locked → right password refused). | Behavior 5 |
| AC-6 | Every refusal (unknown, wrong, locked) runs exactly one `matches` call. | Behavior 6 |
| AC-7 | The lock writes exactly one `ACCOUNT_LOCKED` audit row with the user id as resource id. | Behavior 7; Done when 5 |
| AC-8 | Unknown email: nothing is counted or saved, response unchanged. | Behavior 8; Done when 2 |
| AC-9 | Integration (`AuthApiTests`): 10 wrong passwords then the right one on `/api/auth/login` → 401 with exactly `{"message":"Invalid email or password"}`; the existing legacy tests still pass byte for byte. | Done when 3, 4 |
| AC-10 | `V3__lockout.sql` applied on the running stack; properties commented; `scripts/verify.sh` passes. | Constraints; Done when 1 |
