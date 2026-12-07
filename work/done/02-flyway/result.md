# Result: 02-flyway

**Status:** done · **Branch:** run/02-flyway · SPEC-R2 3.1; REQ-MNT-002, 003; TD-01 repaid

## What was built
- `spring-boot-starter-flyway` + `flyway-mysql` (Boot 4.1.1 BOM, Flyway 12.4.0) in auth, catalog, subscription.
- `db/migration/V1__init.sql` per service = its release 1 `schema.sql`; `ddl-auto=validate`;
  `baseline-on-migrate=true`, `baseline-version=1`; the auth tests' `auth_test` is migrated by Flyway.
- Proofs: a `v1.0-demo` volume starts unchanged (baseline, identical DDL and row counts); a fresh
  volume gets V1 (`1, SQL, 1`) in all three schemas with 12 games and 3 plans; a probe column
  without a migration stops each service (`docs/evidence/run-02-flyway*.txt`).
- ADR-005 (supersedes ADR-004), TD-01 repaid, TD-03 and KNOWN_LIMITATIONS updated, walkthrough
  `flyway-startup.md`, D-80.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 46 passed, 0 failed
VERIFY FULL: PASS
```
Tests: tests 0 failures 0 errors 0 skipped 0 {}. Acceptance: `TOTAL: 7 passed, 0 failed, 2 skipped`.

## Known gaps
- An existing schema that is not release 1 GameFlix (e.g. the Module 3 ERD tables) stops startup; documented (TD-03, ADR-005).
- `validate` does not check foreign keys, unique keys or defaults; only the migrations define them.

## Other ideas (not built)
- A CI step that starts each service against an empty MySQL to prove V1 + validate on every push.
