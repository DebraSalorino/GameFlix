# Review: 09-profiles-api

Reviewer: independent code review (no part in the build), 2026-12-07.
Scope: `git diff main...HEAD` on `run/09-profiles-api`, checked against `spec.md` (contract,
AC-1 to AC-9), `idea.md`, `assumptions.md`, SPEC-R2 3.4, 4.1 and 4.4, D-89, `docs/architecture.md`
and `docs/conventions.md`.

What I ran:
- `scripts/with-env.sh auth ./mvnw -q -B test`: exit 0. All 14 auth test classes pass, including
  ProfileServiceTest (10) and ProfileApiTests (8).
- `work/active/09-profiles-api/acceptance.sh`: 10 passed, 0 failed.
- 10 live requests against :8080 with throwaway users:
  - A duplicate `/api/auth/register` gives 409 `{"message":"Username already taken"}`, so the new
    `@Transactional` does not turn it into a 500.
  - Legacy `/register` gives 200 `{"message":"User registered successfully"}`; a duplicate gives
    409 `{"message":"Username already exists"}`. Both bodies are unchanged.
  - `/api/auth/register` now answers with `selectedProfileId: null` and `profileCount: 1`.
  - A body of `null` on create or select gives 400 `{"message":"Invalid input"}`, not a 500.
  - A name of 30 UTF-16 units (14 é and 8 emoji) is stored.
  - `/api/users/me` shows `selectedProfileId` and `profileCount`.

What I checked and found correct:
- **Who may do what.** Every write checks the account before doing anything. ADMIN may only list;
  ADMIN on POST, PUT, DELETE or select gets 403. A SERVICE token gets 403 from
  `anyRequest().hasAnyRole("USER","ADMIN")`. Another account's profile id gives 404 because the
  lookup is `findByIdAndUserId`.
- **Locking.** `create` and `delete` are `@Transactional` public methods called through the Spring
  proxy from the controller, not from inside the same class, so `findByIdForUpdate` locks the
  account row in the same transaction as the count and the save or delete.
- **Select.** `select` refuses a used, revoked, expired or other account's refresh token. Its save
  uses the optimistic lock on `version`, so a refresh racing with it cannot quietly overwrite it.
- **The `profileId` claim.** `profileId` is written as a number. `UserController`, Catalog's
  `CurrentUser` and Subscription's `CurrentUser` all read it with `getClaimAsString` and
  `Long.parseLong`, which works for a number claim.
- **Migration.** V8 has the foreign key and index. The collation matches `users`.
  `users.username` is VARCHAR(30), so `LEFT(username, 30)` can never cut anything. `schema.sql`
  matches V8.
- **Web frontend.** `UserProfile` is `@JsonIgnoreProperties(ignoreUnknown = true)`, so the two new
  fields in `UserResponse` do not break it.
- **Test fixtures.** They only add the mocked `ProfileService`, stubbed to return null (Mockito's
  default for `Long` really is 0), clear profiles before users, and add the extra `null` argument.
  No assertion was weakened.

## Findings

### 1. should-fix: the AuthService class comment now contradicts the code
`auth-service/src/main/java/com/gameflix/auth/AuthService.java:30`, `:38` and `:128-130`

**What is wrong.** The class Javadoc still says "409 comes from the database constraint, no
@Transactional here". The comment above the class says "Deliberately NOT @Transactional
(SPEC.md section 3): saveAndFlush already runs in its own transaction". The step comment in
`register` says the duplicate "fails here, inside the repository's own transaction". This run puts
`@Transactional` on `register` and `legacyRegister`, so all three are now false. `saveAndFlush`
joins the outer transaction, and the 409 works because the exception leaves the method and rolls
everything back.

**Why it matters.** Debra must explain every line on camera, and these comments tell her the
opposite of what the code does. The change of approach is recorded only in `assumptions.md` item
8, not in D-89, even though it reverses an earlier stated design choice ("never undo silently").

**Fix.** Update the three comments, and add one clause to D-89 (or a new decision) saying that
registration is now one transaction and why the 409 still works.

### 2. should-fix: `select` can race with `delete` and leave a deleted profile on a sign-in
`auth-service/src/main/java/com/gameflix/auth/ProfileService.java:212-218` against `:186-192`

**What is wrong.** `select` checks that the profile exists (`findOwnProfile`) without taking the
account lock and without a transaction. Then it writes the profile id onto the refresh token.
Here is the bad sequence:
1. `select` checks the profile and finds it.
2. `delete` clears the profile from the refresh tokens, deletes the row and commits.
3. `select` saves the token. The save succeeds: the clearing UPDATE matched no row for this token
   yet, so its version did not change.

The sign-in now carries the deleted `profileId`. Every later refresh copies it forward for up to
the refresh token's lifetime.

**Why it matters.** D-89 and `assumptions.md` item 5 promise that "a refresh never issues a token
for a profile that no longer exists". Run 14 will key favorites and play history by this claim.

**Fix.** Make `select` `@Transactional` and call `lockAccount(accountId)` before `findOwnProfile`,
exactly as `delete` does. Alternatively, have refresh drop a `selectedProfileId` that no longer
exists.

### 3. should-fix: clearing a deleted profile scans and locks the whole refresh_token table
`auth-service/src/main/java/com/gameflix/auth/RefreshTokenRepository.java:68`

**What is wrong.** The query is
`UPDATE VERSIONED RefreshToken t SET t.selectedProfileId = NULL WHERE t.selectedProfileId = :profileId`.
`refresh_token.selected_profile_id` has no index (V5 indexes only `token_hash`, `family_id` and
`user_id`). Under InnoDB's default REPEATABLE READ, an UPDATE without a usable index locks every
row it scans, together with the gaps between them. Those locks last until the delete transaction
commits.

**Why it matters.** During every profile deletion, refreshes, logouts and password changes of
**all** accounts wait on those locks, and the lock footprint grows with the table. There is also a
deadlock path for the same account:
- `delete` holds the `users` row (FOR UPDATE) and then wants `refresh_token` rows.
- A password change holds that account's `refresh_token` rows (`revokeAllForUser`) and then flushes
  the `users` row.

MySQL would kill one of them, and the user would see a 500.

**Fix.** Narrow the query with `t.userId = :userId AND ...`, passing `accountId` through
`clearSelectedProfile`. That uses `ix_refresh_token_user` and touches only this account's rows.
Adding an index on `selected_profile_id` would also work.

### 4. should-fix (document it): select and delete can sign out a device that did nothing wrong
`auth-service/src/main/java/com/gameflix/auth/RefreshTokenService.java:199`, `RefreshTokenRepository.java:68`, `RefreshTokenService.java:143-147`

**What is wrong.** `selectProfile`'s save and `clearSelectedProfile` (`UPDATE VERSIONED`) both
raise the token's `version`. Suppose a refresh of the same token loaded it before the bump and
saves after it. The refresh's `consume` then hits `OptimisticLockingFailureException`, and run 06
treats that as token reuse: it revokes the whole family and the device is signed out. For example:
- device B refreshes in the same moment that device A deletes the profile B had selected; or
- one tab calls select while another tab refreshes.

The version bump itself is correct: without it, `consume`'s full-row update would write the old
`selected_profile_id` back. But the result is a false theft alarm.

**Why it matters.** It is rare, but it is a new way to be signed out, it is not documented, and
the run 10 pages will call select and refresh.

**Fix.** At minimum, add a TECH_DEBT or KNOWN_LIMITATIONS line next to TD-14.

### 5. nit: a seeder crash can leave the administrator with no profile, permanently
`auth-service/src/main/java/com/gameflix/auth/DataSeeder.java:82-84`

**What is wrong.** The administrator and its profile are saved in two separate transactions. If
the profile insert fails, the administrator exists without a profile. On the next start the
seeder sees the administrator already exists and skips, so the profile is never created. This
breaks "every account has at least one profile".

**Fix.** Put `@Transactional` on the seeding method, or have it create the missing profile when
the administrator already exists.

### 6. nit: registration now holds a database connection during the bcrypt hash
`auth-service/src/main/java/com/gameflix/auth/AuthService.java:109-117` and `:202-205`

**What is wrong.** The transaction starts, and takes a pooled connection, before
`passwordEncoder.encode`. Each registration therefore holds a connection for the whole bcrypt
time.

**Fix.** Harmless at demo scale and mitigated by the run 08 rate limit. Hashing before the
transactional section would avoid it, but that needs a second bean or a TransactionTemplate.
Mention it if asked.

### 7. nit: `/me` can report a profile that was just deleted
`auth-service/src/main/java/com/gameflix/auth/UserController.java:52-57`

**What is wrong.** `selectedProfileId` is copied from the access token without checking that the
profile still exists. After a delete, both the token claim and `/me` keep naming the deleted
profile for up to 15 minutes, the access token's lifetime. That is inherent to stateless tokens,
but it is not in KNOWN_LIMITATIONS.

**Why it matters.** Run 14's Catalog calls will receive this id.

### 8. nit: nothing tests that V8 gives existing accounts a profile
`work/active/09-profiles-api/acceptance.sh` (AC-1)

**What is wrong.** The only check of V8's INSERT is a grep of the SQL file. AC-1 says "V8 gives
every existing user one", yet no test or recorded query shows an account created before V8 having
a profile afterwards.

**Fix.** A `SELECT COUNT(*) FROM users u LEFT JOIN profile p ON ...` check on the demo volume,
kept as evidence, would close this.

### 9. nit: a rename racing with a delete gives a 500, not a 404
`auth-service/src/main/java/com/gameflix/auth/ProfileService.java:162-169`

**What is wrong.** `update` is neither transactional nor locked, and with open-in-view off the
loaded profile is detached. If `delete` runs between `findOwnProfile` and `save`, the merge finds
no row and Hibernate throws an optimistic-lock or stale-state error. The user then gets a 500
instead of 404 "Profile not found". It is very rare.

**Fix.** `@Transactional` on `update` would at least keep it in one persistence context.

### 10. nit: `select` does not treat a used refresh token as reuse
`auth-service/src/main/java/com/gameflix/auth/RefreshTokenService.java:190-195`

**What is wrong.** When `select` receives an already-used refresh token, it answers 401 without
revoking the family. `/refresh` treats the same token as theft (REQ-SEC-005).

**Why it matters.** It is defensible: the caller already holds a valid access token for the same
account, and select grants nothing new. Still, D-89 should state it, so that "a used token is
reuse" is not assumed to hold everywhere.

No blockers. Nothing in the diff lets one account read, change or select another account's
profiles; legacy bodies are unchanged; duplicate registration still gives 409; and all tests and
acceptance checks pass. Findings 1 to 3 should be fixed before the run is marked done; finding 4
needs at least a recorded limitation.

## Resolution (by the builder, after the review)
1. Fixed by removing `@Transactional` from `register` and `legacyRegister` (SPEC.md section 3
   keeps AuthService without it), so the existing comments are true again; the gap is in
   KNOWN_LIMITATIONS and assumptions item 8. This also settles finding 6.
2. Fixed: `select` is `@Transactional` and locks the account before checking the profile.
3. Fixed: `clearSelectedProfile(userId, profileId)` filters on `user_id` (indexed).
4. Recorded as TD-18.
5. Kept, same choice as finding 1 (separate inserts); in KNOWN_LIMITATIONS.
7. Recorded in KNOWN_LIMITATIONS.
8. Kept: V8's insert ran on the live database during the full verify (existing accounts there
   have profiles); no separate test.
9. Fixed: `update` is `@Transactional`.
10. Recorded in D-89.
