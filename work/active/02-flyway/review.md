# Review: 02-flyway

Independent review of `git diff main...HEAD` on branch `run/02-flyway` (commits f602f44, f565922)
against `spec.md` (AC-1 to AC-10), `idea.md`, `assumptions.md`, `docs/SPEC-R2.md` section 3.1,
`docs/conventions.md` and `docs/architecture.md`. Reviewer: Claude Code subagent, 2026-12-07.

## What I checked and found correct
- **AC-1:** all three API poms add `org.springframework.boot:spring-boot-starter-flyway` and
  `org.flywaydb:flyway-mysql` with no `<version>`. Both are managed by the local
  `spring-boot-dependencies-4.1.1.pom` (Flyway 12.4.0). `web-frontend` has neither.
- **AC-2 / AC-10:** each `V1__init.sql` has the same CREATE TABLE text as its `schema.sql`. It
  also matches the JPA entities (`User`, `Game`, `Genre`, `Plan`, `RegionCurrency`,
  `Subscription`, `PlaySession`): column names, lengths, `decimal(10,2)`, `text`,
  `VARCHAR(20)` enums, nullability, unique-key names, and `@JoinTable`/`@CollectionTable`
  primary keys. I compared `SHOW CREATE TABLE` for all 9 tables in the live, Flyway-created
  volume against the `schema.sql` files, ignoring `AUTO_INCREMENT` counters: they are
  identical. `auth_test.users` is identical too.
- **AC-3:** each of the three `application.properties` has `validate`, `baseline-on-migrate=true`
  and `baseline-version=1`, each with an accurate comment for a learner.
  `grep -r ddl-auto=update */src/main` prints nothing, and the test profile has no
  `create-drop`.
- **AC-4 / AC-5 (live):** `flyway_schema_history` holds `1, SQL, V1__init.sql, success=1` in
  `auth`, `catalog`, `subscription` and `auth_test`. There are 12 games and 3 plans.
  `acceptance.sh` gives 7 PASS, 0 FAIL, 2 SKIP (AC-9, AC-10).
- **AC-6:** the transcript shows exit code 1 and `Schema validation: missing column
  [flyway_probe] in table [...]` for each service. `flyway_probe` is gone from the code.
- **Unit tests need no MySQL:** the only `@SpringBootTest` is in `auth-service`
  (`AuthApiTests`). Catalog, subscription and frontend have no `@SpringBootTest` or
  `@DataJpaTest`, so Flyway auto-configuration never starts in their tests.
- **`auth_test` safety:** Flyway's `clean` is disabled by default and nothing turns it on. The
  tests still clear `users` in `@BeforeEach`. CI creates `auth_test` through `MYSQL_DATABASE`,
  which grants `gameflix_auth` full rights, and locally `docker/mysql-init/01-schemas.sh:30`
  grants them. So Flyway can create its tables, including the foreign keys, in both places.
  Nothing in `.github/workflows/ci.yml` or `scripts/` assumes that Hibernate creates tables.
- **Records:** ADR-005 exists. ADR-004 carries "Superseded by ADR-005", the ADR index agrees,
  TD-01 is marked repaid, the Flyway row is removed from KNOWN_LIMITATIONS, and D-80 is logged
  as Pending review. The walkthrough is accurate.

## Findings

1. **should-fix**: `docs/adr/ADR-005-flyway-migrations.md:31`, `docs/TECH_DEBT.md:10` (TD-03),
   `auth-service/README.md:47-54`.
   **What is wrong:** `baseline-on-migrate=true` treats *any* non-empty schema that has no
   history as version 1. The records say an old database is "baselined without being
   corrected", but the real result is that the service will not start. Two cases:
   - The auth README's own standalone setup reuses the Module 3 `auth` schema ("`auth`
     already exists from Module 3"). If that schema has the ERD tables but no `users` table,
     Flyway baselines it, skips V1, and `validate` stops startup with "missing table [users]".
   - If it holds the Module 4 `users` table (role `ENUM`), `validate` is likely to reject the
     `role` column type.

   TD-03's "cost if left" ("would fail legacy registration") now understates the effect.
   **Why it matters:** Debra must explain this on camera, and a documented setup path now
   fails. ADR-005, TD-03 and KNOWN_LIMITATIONS should say: "a non-empty schema without
   Flyway history is assumed to be release 1; any other existing schema stops startup".
   Alternatively, the README's standalone steps should say to use an empty schema.

2. **should-fix**: `auth-service/src/test/java/com/gameflix/auth/AuthApiTests.java:62`.
   **What is wrong:** the annotation comment still reads "(auth_test database, create-drop)".
   **Why it matters:** the conventions require comments for a learner that are correct.
   This one now describes behaviour that was removed in this run.

3. **should-fix**: `catalog-service/schema.sql:2-4`.
   **What is wrong:** the old header lines were not changed. They still say "Hibernate
   creates these tables with ddl-auto=update" and that the file "could become the first Flyway
   migration". The new lines 5-7, directly below, say the opposite. The auth and subscription
   headers were reworded ("Originally created by Hibernate in release 1"); catalog's was not.
   **Why it matters:** the file contradicts itself. This also goes against the run's aim of
   leaving nothing that still assumes Hibernate creates tables.

4. **nit**: `auth-service/README.md:116-119` (and `:169`).
   **What is wrong:** section 5 still says the running app uses `ddl-auto=update` and that the
   tests use `create-drop` "set only in `src/test/resources/application-test.properties`".
   The new banner at line 12 says that section 5 describes release 1, but the sentence about
   the test file is now false as a statement about the file.
   **Fix:** add one line under the section 5 heading: "Release 2: replaced by Flyway +
   validate (ADR-005)".

5. **nit**: `docs/adr/README.md:5`.
   **What is wrong:** "All four were accepted by Debra" is now wrong, because the index lists
   five ADRs. ADR-005's own status (`ADR-005...md:3`, "Accepted") also hides that its details
   rest on D-80, which is still "Pending review".

6. **nit**: `docs/evidence/run-02-flyway.txt:25-33`.
   **What is wrong:** the transcript is not verbatim. Each prompt line shows
   `SELECT version, success`, but the output header is `version  type  success`, so the query
   that ran also selected `type`. Evidence should show the command that actually ran.

7. **nit**: `docs/evidence/run-02-flyway.txt:3-11`.
   **What is wrong:** AC-4 asks for a volume "created by the `v1.0-demo` build". The evidence
   says "the release 1 build" and gives no proof of where the volume came from, such as the
   image or commit the services ran, or the age of the volume. The "before" section also
   gives only row counts and table names, not `SHOW CREATE TABLE`.
   **Why it matters:** `validate` does not check foreign keys, unique keys or defaults. So
   assumption 3 ("a fresh and a baselined database then have identical tables") is asserted,
   not shown, for the baselined case. The fresh case I confirmed myself (see above). Saving
   the `SHOW CREATE TABLE` output of the baselined volume would close this. It can no longer
   be done on the current volume, which was reset.

8. **nit**: `work/active/02-flyway/plan.md` step 6 and `README.md`.
   **What is wrong:** the plan says "module READMEs and root README mention Flyway". The root
   `README.md` is unchanged.
   Also still to do at the result step (RUN-PROTOCOL step 8), and not in the diff yet:
   - a `docs/VERIFICATION.md` entry for the migrations and validation;
   - `docs/STATUS.md`;
   - `CHANGELOG.md`;
   - a saved `scripts/verify.sh` (full) output for AC-9. There is no surefire output in
     `target/` to confirm AC-7's "all 54 tests pass". `acceptance.sh` only counts `@Test`
     annotations.

No blockers. The migrations, dependencies, properties and the test-profile change are correct,
and the live database agrees with them. Findings 1 to 3 should be fixed before merge.

## Resolution (by the builder, after the review)
1. Fixed: ADR-005, TD-03, `KNOWN_LIMITATIONS.md` and the auth README (sections 2 and 5) now say
   that any non-empty schema without Flyway history is assumed to be release 1, and that any
   other existing schema stops startup; use an empty schema.
2. Fixed: the `AuthApiTests` annotation comment describes Flyway and the per-test cleanup.
3. Fixed: the catalog `schema.sql` header no longer contradicts itself.
4. Fixed: a release 2 note under the auth README's section 5.
5. Fixed: the ADR index wording; ADR-005's status says its D-80 details are pending review.
6. Fixed: the evidence shows the commands exactly as they ran.
7. Fixed: the baseline proof was redone with the real `v1.0-demo` build in a throwaway worktree
   (separate Compose project on spare ports): all 9 tables' `SHOW CREATE TABLE` and row counts are
   identical before and after run 02's code started on that volume; history went from none to
   BASELINE 1 in each schema. `docs/evidence/run-02-flyway.txt`.
8. Fixed: root README mentions Flyway; `VERIFICATION.md`, `CHANGELOG.md`, `STATUS.md` updated in
   the result step; the full verify output is in `result.md` (verify runs all tests with `-q`, so
   a failing test would fail it; the count of 54 is the `@Test` count, unchanged).
