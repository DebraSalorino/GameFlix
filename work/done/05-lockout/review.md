# Review: 05-lockout

Independent review of `git diff main...HEAD` on `run/05-lockout` (commits bbec53b, 4fc9258) against
`spec.md` (contract, AC-1..AC-10), `idea.md`, `assumptions.md`, SPEC-R2 4.2, `docs/architecture.md`,
`docs/conventions.md`. Reviewer ran, 2026-12-07:

- `work/active/05-lockout/acceptance.sh`: 15 passed, 0 failed, 0 skipped (V3 applied on the live stack,
  live 10-wrong-then-right gives 401 with the generic body).
- `scripts/with-env.sh auth ./mvnw -q test`: exit 0. LockoutTest 8/8, AuthApiTests 17/17,
  AuthServiceTest 7/7, every other suite green.
- `SHOW CREATE TABLE auth.users` on the live stack matches `schema.sql` exactly. The entity validates
  (`ddl-auto=validate`).

Checked and found correct: the window boundary (a failure at exactly start + 15 min still counts,
as assumptions.md 3 says), the lock when the count reaches max (`>=`), the reset of count and window
when the lock is set, so the first wrong attempt after a lock expires starts a new window at 1, exactly
one `matches` on every path (unknown, wrong, locked, right), nothing counted or saved for unknown
accounts or a missing legacy username, the legacy body unchanged (same exception, existing legacy tests
untouched and green), no secret in the audit map (`lockedUntil` only; it passes AuditService's
forbidden-key check), the actor `AuditActor.system()`, the migration and entity agree, every property
has a comment, and no assertion in `AuthServiceTest` was weakened (only the constructor call changed).

## Findings

### 1. should-fix: concurrent logins lose updates, and a stale save can wipe out an active lock
`auth-service/src/main/java/com/gameflix/auth/AuthService.java:225-269`, with `:244` and `:268`

`checkPasswordWithLockout` reads the user, spends about 100 ms in bcrypt, then calls `save(user)`.
`open-in-view=false` and no transaction, so the user is detached and `save` merges it: Hibernate
writes the whole stale row, `locked_until` included. Two effects:
- **The counter can be raced.** k parallel wrong attempts all read count c and all write c+1, so an
  attacker who sends requests in parallel gets about k guesses for each increment.
- **The lock can be undone.** A request that read the row before the 10th failure committed
  writes `locked_until = NULL` (its stale value) when it saves afterwards, on either the
  wrong-password path (`:268`) or the right-password clear (`:244`). An attacker who keeps requests
  in flight overwrites each lock as soon as it is set.

Two requests that both see count 9 also write two `ACCOUNT_LOCKED` rows (AC-7 says "exactly one").

Why it matters: REQ-ACC-023 exists to stop password guessing, and a parallel client gets past it.
Rate limiting (run 08) is in the frontend, so it does not protect `/api/auth/login` when it is called
directly. None of this appears in D-83, KNOWN_LIMITATIONS or TECH_DEBT. Fix, simplest first:
(a) Use targeted `@Modifying` UPDATE statements: increment with
`failed_login_count = failed_login_count + 1`, set the lock with
`WHERE locked_until IS NULL OR locked_until < :now`, and never write `locked_until` on the failure
or success path.
(b) Add `@Version` and treat an optimistic-lock conflict as a generic 401.
(c) At minimum, record it as a known limitation and TECH_DEBT entry and add it to D-83, so Debra can
explain it on camera.

### 2. should-fix: the "timing reveals nothing" claim is false; the extra database writes are a new, undocumented side channel
`AuthService.java:228-229` (the comment), `:244`, `:268`; `docs/walkthroughs/account-lockout.md` step 2

The bcrypt work is equal on every path, but the database work is not:
- unknown account: no write
- known account, wrong password, not locked: merge (SELECT plus UPDATE plus commit)
- known account, locked: no write
- known account, lock reached: UPDATE plus an audit INSERT

So "known with a wrong password" and "locked" can each be told apart from "unknown" by timing, with
enough samples. Before this run, all failures cost the same. The spec requires the asymmetry ("nothing
counted or saved" for unknown accounts), so this is not a contract breach. But the `// SECURITY:`
comment says "the response time does not reveal whether an account is locked", and the walkthrough
says "timing reveals nothing". Both are inaccurate, and Debra has to defend them. Account existence
already leaks through the 409 on registration, so the real cost is small. Correct the comment and the
walkthrough, and add a KNOWN_LIMITATIONS row.

### 3. should-fix: D-83 (attempts during a lock are neither counted nor extend it) has no test
`auth-service/src/test/java/com/gameflix/auth/LockoutTest.java` (no test for it); spec rule 3,
"the count is not changed"

While locked, only the right password is tried (AC-6 step 3), and that test does not check the
state afterwards. Nothing sends a wrong password during the lock and then asserts that
`lockedUntil`, `failedLoginCount` and `failedLoginWindowStart` are unchanged and that `save` and
`auditService` were not called. Moving the `locked` check below the counting code, which would count
attempts and extend the lock (the alternative D-83 rejected), passes every test. Add one test: lock,
send a wrong password at lock + 1 min, assert nothing changed.

### 4. nit: the window boundary and the "fresh start after expiry" are correct but untested
`LockoutTest.java:243-255`; `AuthService.java:252`

AC-4 tests 16 minutes only. Changing `isBefore(now)` to `!isAfter(now)` (so exactly 15:00 starts a
new window, against assumptions.md 3) passes every test. Likewise nothing sends a wrong password after
a lock expires and asserts count 1 with a new window; the code is correct only because
`User.lockUntil` resets both. Add a test at exactly T0 + 15 min (still the same window, so the 10th
locks) and one wrong attempt at lock + 31 min (count 1, not locked).

### 5. nit: the success-path save is not proven by any test
`AuthService.java:242-245`

LockoutTest shares one in-memory `User`, so `clearFailedLogins()` looks effective even without
`save`. AuthApiTests covers only the lock path. Deleting line 244 passes every test, but then the
count is never cleared in the database. Either add `verify(userRepository).save(user)` to AC-1, or
add an integration test: 9 wrong, then right, then 9 wrong again, then right gives 200.

### 6. nit: the AC-7 test does not check the actor or the audit content
`LockoutTest.java:331-332`

It uses `any(AuditActor.class)` and `anyMap()`. Assumption 2 (system actor) and the "no secret in the
map" property are therefore unchecked. Use `eq(AuditActor.system())` (if `AuditActor` is a record)
and `eq(Map.of("lockedUntil", lockTime.plus(30 min).toString()))`.

### 7. nit: `lockedUntil` is never cleared, and its Javadoc says it can be
`auth-service/src/main/java/com/gameflix/auth/User.java:172`

"or null if it never was or was cleared": no method sets it back to null. After a lock expires, the
past value stays forever. That is harmless to the logic, but the Javadoc is wrong, and an
administrator view (run 21) would show stale locks. Fix the Javadoc, or clear the field in
`clearFailedLogins()`.

### 8. nit: the audit row is written before the lock is saved
`AuthService.java:265-268`

Neither `AuditService.record` nor this method is transactional. If `userRepository.save(user)`
fails after `record`, the log says "ACCOUNT_LOCKED" for an account that is not locked, and the client
gets a 500 instead of the generic 401. Saving first, then auditing, is the safer order.

### 9. nit: records
- `assumptions.md` 3 (the boundary rule) is a choice the spec leaves open but is not in
  DECISION_LOG (D-83 covers 1, 2 and 4 only). CLAUDE.md asks for every choice to be logged.
- `auth-service/src/test/java/com/gameflix/auth/AuthServiceTest.java:69` still says "built by hand
  from the three mocks"; it is four now, plus a clock.
- `docs/STATUS.md` is not in the diff (it may be planned for the close-out commit).

No blocker. Every AC-1..AC-10 holds as written, and the tests and acceptance checks pass. Findings 1
and 2 are real security gaps that the records do not mention.

## Resolution (by the builder, after the review)
1. Fixed: `users.version` (`@Version`, `V4__users_version.sql`) and `AuthService.recordFailure`,
   which re-reads the account and re-applies the failure when a parallel save won (up to 3 tries);
   a stale copy can no longer erase a lock. Test `parallelSaveConflict_reloadsAndCountsOnFreshCopy`. (D-84)
2. Fixed: the `// SECURITY:` comment and the walkthrough now state the small timing difference;
   KNOWN_LIMITATIONS has a row.
3. Fixed: `wrongPasswordDuringLock_isNotCounted_andDoesNotExtendLock`.
4. Fixed: `failureAtExactlyFifteenMinutes_countsInSameWindow`, `wrongPasswordAfterLockExpires_startsFreshCount`.
5. Fixed: `successAfterFailures_savesClearedCount`.
6. Fixed: `lockAuditRow_hasSystemActorAndLockEnd` pins actor and map.
7. Fixed: `getLockedUntil` Javadoc says a past time means the lock is over.
8. Fixed: the audit row is written only after the save succeeds.
9. Fixed: D-84 records the boundary rule; the AuthServiceTest Javadoc; STATUS at closing.
