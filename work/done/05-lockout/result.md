# Result: 05-lockout

**Status:** done · SPEC-R2 4.2; REQ-ACC-023, 025; D-69, D-83, D-84

## What was built
- `V3__lockout.sql` (count, window start, lock end) and `V4__users_version.sql` (optimistic locking).
- `AuthService.checkPasswordWithLockout` / `recordFailure`, used by `/api/auth/login` and legacy `/login`:
  10 failures in 15 minutes lock for 30 minutes; one bcrypt check on every path; generic 401; locked
  attempts not counted; parallel saves retried on the fresh row; ACCOUNT_LOCKED audit row after the save.
- Tests: 163 → 0 (LockoutTest 14, AuthApiTests +1).

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 55 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 15 passed, 0 failed, 0 skipped`.

## Known gaps
- No administrator unlock yet (run 21); no lock-notice email (D-65). Status-based refusal waits for run 24.
- Small timing difference between a counted failure and an unknown/locked account (KNOWN_LIMITATIONS).

## Other ideas (not built)
- A flow check that locks a throwaway account (kept out to avoid slowing every verify).
