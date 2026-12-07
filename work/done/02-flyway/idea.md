# Flyway migrations

## Goal
Make every schema change a versioned, reviewable migration (REQ-MNT-002, 003). This repays
TD-01 and is the base for every later run that adds a table or column. SPEC-R2 section 3.1.

## Who it is for
Later runs, and anyone maintaining the database.

## Behavior
- Each API service gets Flyway and a `V1__init.sql` that equals its current `schema.sql`.
- `spring.jpa.hibernate.ddl-auto=validate` in all three; `baseline-on-migrate=true`,
  `baseline-version=1`.
- Fresh volume: after `scripts/demo-reset.sh`, each schema has a `flyway_schema_history` table
  with version 1 marked successful, and the 12 seeded games and 3 plans exist.
- Existing volume (tables made by Hibernate): the service starts, records a baseline at
  version 1 and changes nothing.
- Failure case: add a field to an entity without a migration and the service refuses to start
  with a schema-validation error naming the column (prove it in a test, do not leave it in).
- The auth integration tests migrate `auth_test` with Flyway.

## Out of scope
Any new table or column. Changing seed data. Flyway in the frontend (it has no database).

## Constraints
Use Spring Boot 4.1.1's own Flyway starter and the MySQL Flyway module; check the artifact
names in the Boot dependency list before adding them. Unit tests must still need no MySQL.
`schema.sql` at each module root stays as documentation. `ADR-004` gets the line "Superseded
by ADR-005" and a new `docs/adr/ADR-005-flyway-migrations.md` explains the change.

## Depends on
01-safety-net.

## Done when
1. `scripts/verify.sh` passes.
2. After `scripts/demo-reset.sh`, `SELECT version, success FROM flyway_schema_history` returns
   `1, 1` in each of `auth`, `catalog` and `subscription` (save the output as evidence).
3. Starting against a volume created by the `v1.0-demo` build succeeds without data loss
   (evidence: row counts of `users` and `game` before and after).
4. A test in each service proves startup fails when an entity has an unmapped column, or, if
   that needs a database, the proof is a saved transcript in `docs/evidence/`.
5. No `ddl-auto=update` remains: `grep -r "ddl-auto=update" */src/main` prints nothing.
6. TD-01 is marked repaid in `docs/TECH_DEBT.md`; ADR-005 exists.
