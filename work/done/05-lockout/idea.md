# Account lockout

## Goal
Lock an account for 30 minutes after 10 failed logins within 15 minutes (REQ-ACC-023, 025).
SPEC-R2 section 4.2.

## Who it is for
Account owners, protected from password guessing.

## Behavior
With user `debra_s` / `debra@example.test`:
- 9 wrong passwords, then the right one → 200 and the failure count resets.
- 10 wrong passwords inside 15 minutes → the account is locked. The right password one second
  later → the same 401 `{"message":"Invalid email or password"}` as any failure.
- 31 minutes after the lock, the right password → 200.
- 9 failures, then a 10th failure 16 minutes after the first → a new window starts at 1; no lock.
- The legacy `POST /login` behaves the same and keeps its exact 401 body
  `{"message":"Invalid username or password"}`.
- Every refusal still runs exactly one password-hash comparison.
- A lock writes an audit row `ACCOUNT_LOCKED` with the user id.
- Unknown email: nothing is counted; the response is unchanged.

## Out of scope
The lock-notice email. The administrator unlock endpoint (run 21). Rate limiting (run 08).

## Constraints
Migration adds `failed_login_count`, `failed_login_window_start`, `locked_until` to `users`.
Rules live in `AuthService` using the `Clock`. Properties `gameflix.lockout.max-failures` (10),
`gameflix.lockout.window-minutes` (15), `gameflix.lockout.minutes` (30). Decision D-69: a
locked account gets the generic 401, never a different status.

## Depends on
02-flyway, 03-audit-and-correlation.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests cover each bullet above with a fixed `Clock` (9 then success; 10 then locked;
   unlock after 30 minutes; window restart; unknown email).
3. An integration test in `AuthApiTests` posts 10 wrong passwords, then the right one, and gets
   401 with the generic body.
4. The existing legacy-endpoint tests still pass byte for byte.
5. A test proves the lock writes one `ACCOUNT_LOCKED` audit row.
