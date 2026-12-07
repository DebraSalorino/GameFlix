# Review: 14-play-history

Reviewer: independent code review (Claude Code, no part in the build), 2026-12-07.
Scope: `git diff main...HEAD` on `run/14-play-history` against `spec.md` (contract, AC-1 to AC-6),
`idea.md`, `assumptions.md`, SPEC-R2 3.2, 3.5, 4.4, 6.3, 6.5, 8.2, 8.4, D-92, D-93, rules E-1/E-2,
`docs/architecture.md`, `docs/conventions.md`.

## What was checked and held up
- Tests: `mvnw test` in auth (with `.env`), catalog and web-frontend: all pass, 0 failures, 0 errors.
- `acceptance.sh`: 12 passed, 0 failed, 0 skipped.
- The running stack: Flyway applied V5 ("Migrating schema `catalog` to version 5"). Live, with a
  throwaway user (id 15, profiles 15 and 16): two plays of game 1 gave `playCount` 2, then the list
  showed `available: true`. An unknown game and a body without `gameId` both gave 404. `/games/popular`
  without a token gave `[1, 9, 2, 5]`, so the played game ranks first. `DELETE` of profile 16
  through Auth gave 204. The database then had no `play_history` or `favorite` rows for profile 16,
  profile 15's row was still there, and the Auth profile was gone. So the JPQL bulk deletes on the
  embedded-id path work on Hibernate 7, and `deleteLibrary`'s `@Transactional` applies: the
  controller calls it through the Spring proxy, with no self-invocation. The
  `@Modifying` queries would otherwise throw `TransactionRequiredException`.
- Popular ordering: `List.sort` is stable (TimSort), so the repository's release-date-desc/id-asc
  order survives as the tie-break, as the spec requires. `SUM(int)` → `Long` matches `GamePlayCount`.
- `/api/v1/games/popular` vs `/games/{gameId}`: Spring MVC prefers the literal path. Security: the
  `GET /api/v1/games/{gameId}` permitAll matcher covers it. Both are proven by
  `PopularGamesJsonTest.popular_withoutToken_returnsArray` and by the live call.
- Auth `ProfileService.delete`: the own-account, lock, exists and not-last checks come before the
  Catalog call. On `CatalogUnavailableException` (a RuntimeException) the transaction rolls back
  and nothing is cleared, deleted or audited. `requireOwnAccount` means ADMIN cannot delete another
  account's profile, so the forwarded token's `sub` always equals the account. Catalog accepts no
  SERVICE token here (403, tested).
- `RequestContextHolder` outside a request returns null, and the client then just omits the
  correlation headers. Compose sets `CATALOG_BASE_URL` with no `depends_on`. The test fixture
  changes only add the new constructor argument or token; no assertion was weakened.
- Web: `#temporals.format(Instant, pattern, 'UTC')` follows the `account.html` precedent and
  renders in the tests. `history.html` matches the reviewed `favorites.html` pattern: `<main>`,
  alt text, a link only when available, no script. The flow-check `"200 -> "` is a real signal:
  `ServiceErrorHandler` error pages are 401 redirects or 404/429/502/503, never 200.

## Findings

1. **should-fix**: `auth-service/src/main/java/com/gameflix/auth/CatalogClient.java:76-79`.
   Every failure is swallowed without a log line or a chained cause. Connection refused, a 5 s
   timeout, a Catalog 500, or a 401 for an unknown `kid` during key rotation all become the same
   503 with nothing in Auth's log. Mapping 4xx to 503 is what SPEC-R2 4.4 and D-93 ask for ("any
   failure"), so the status is right. But a 401/403 is a configuration fault that "try again later"
   will never fix, and today the operator cannot tell it apart from Catalog being down. Add a
   `log.warn` with the HTTP status or exception class and no token or body, per conventions. Also
   pass the cause to the exception (`super(message, cause)`).

2. **should-fix**: `docs/TECH_DEBT.md:28` (TD-21) and `work/active/14-play-history/assumptions.md:5`
   describe the race wrongly. Two concurrent *repeat* plays do undercount (a lost update). Two
   concurrent *first* plays work differently. Both requests see no row and both `save` a new
   assigned-id entity, which Spring Data does as merge, so SELECT then INSERT. The second INSERT
   hits the primary key and throws `DataIntegrityViolationException`. Catalog's
   `handleEverythingElse` turns that into **500 "Something went wrong"**, not a quiet undercount
   (`PlayHistoryService.java:78-79`). This matters for run 18, where Subscription calls this
   endpoint after a session starts. Correct the TD-21 and assumption text. The listed upsert fix
   covers both cases.

3. **should-fix**: Auth's `CatalogClient` has no test at all. `ProfileServiceTest` and
   `ProfileApiTests` mock the whole class. So three parts of the spec contract are never
   exercised: the `Authorization: Bearer` header, the forwarding of `X-Correlation-Id` and
   `X-Forwarded-For` from the request attributes, and "any failure → `CatalogUnavailableException`".
   A small `MockRestServiceServer` test covers them. Bind it to a `RestClient.Builder`, which
   needs a package-private constructor that takes the builder. It needs one success case with
   the headers and one error case.
   Likewise, AC-3's "only the token's own user" is proven only by checking the arguments a mock
   received (assumption 8 admits this). The JPQL `WHERE` clause itself is untested by any automated
   check. It worked in my live run, so this is coverage, not a bug.

4. **nit**: `catalog-service/src/main/java/com/gameflix/catalog/PlayHistoryService.java:72-80`.
   Suppose a row exists for this (profile, game) but belongs to another `user_id`. Then the
   method does nothing and the controller still answers 204. Profile ids are auto-increment and
   never reused, so this cannot happen today. But the `// SECURITY:` comment describes a check
   whose outcome is silent. Either throw, or say in the comment that the play is deliberately
   dropped, so Debra can explain the third branch.

5. **nit**: `PlayHistoryService.java:96`. `list` issues one `gameRepository.findById` per history row
   (N+1). One `findAllById` on the game ids plus a map does the same thing in a single query. This
   is harmless at seed-data size.

6. **nit**: `catalog-service/src/main/java/com/gameflix/catalog/SecurityConfig.java:65`.
   `/api/v1/games/popular` is public only because `"{gameId}"` happens to match the word
   "popular". Neither the matcher nor its `// SECURITY:` comment mentions popular. Listing
   `"/api/v1/games/popular"` explicitly, or adding a clause to the comment, makes the rule
   explainable on camera and safe if `{gameId}` is ever constrained to digits.

7. **nit** (accepted risk, recorded): `auth-service/src/main/java/com/gameflix/auth/ProfileService.java:192-200`.
   The account row's `FOR UPDATE` lock and a pooled DB connection stay held across an HTTP call
   of up to 7 s. A Catalog success followed by a failed Auth commit leaves the library deleted
   and the profile kept. Both are written down in assumption 4 and D-93, so no change is needed
   for release 2. I list it only so the reviewer of D-93 sees it.

No blockers found.

## Resolution (by the builder, after the review)
1. Fixed: `CatalogClient` logs the failure (HTTP status or exception class, never a token or
   body) and passes it as the cause of `CatalogUnavailableException`.
2. Fixed in code, not only in the text: a first play that hits the primary key re-reads the row
   and counts as a repeat (test `firstPlayRace_countsAsRepeat`); TD-21 and assumption 2 corrected
   (only simultaneous repeat plays can undercount).
3. Fixed: `CatalogClientTest` with `MockRestServiceServer` (token, correlation and forwarded-for
   headers; 500 and 401 → `CatalogUnavailableException`), via a package-private constructor that
   takes a `RestClient.Builder`. The JPQL scoping is covered by the reviewer's live run only.
4. Fixed: the comment says another account's row means the play is dropped on purpose.
5. Kept (N+1 at seed size); same pattern as favorites (TD-20).
6. Fixed: `/api/v1/games/popular` is listed explicitly in the public GET rule.
7. Recorded already (assumption 4, D-93).
