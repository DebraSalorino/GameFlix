# ADR-005: Flyway migrations create every table; Hibernate only validates

**Status:** Accepted (Debra's D-65 reverses D-05; SPEC-R2 section 3.1; built by run 02-flyway)
· **Date:** 2026-12-07 · **Supersedes:** ADR-004

## Context
Release 1 let Hibernate create tables (`ddl-auto=update`, ADR-004). Release 2 adds many tables
and columns. With `update`, schema changes are invisible in review, a column is never renamed or
dropped, and the live schema can drift from the code (TD-01, REQ-MNT-002, 003). The database
created by the graded release 1 demo must keep working.

## Decision
- Each API service uses Spring Boot 4.1.1's `spring-boot-starter-flyway` with `flyway-mysql`.
- `src/main/resources/db/migration/V1__init.sql` in each service is that module's release 1
  `schema.sql`, unchanged. Every later change is a new numbered file (`V2__...`); a committed
  migration is never edited.
- `spring.jpa.hibernate.ddl-auto=validate`: Hibernate checks the tables against the entities and
  refuses to start on a mismatch (proved in `docs/evidence/run-02-flyway-validation.txt`).
- `spring.flyway.baseline-on-migrate=true` and `baseline-version=1`: a release 1 database (tables
  but no Flyway history) is recorded as version 1 and left unchanged; an empty one runs V1.
- Seed data stays in each `DataSeeder`, which runs after Flyway. `schema.sql` stays as
  documentation, regenerated after a migration changes the schema.
- The auth integration tests' schema `auth_test` is migrated by Flyway too.

## Consequences
- + Every schema change is a reviewable SQL file in Git, applied in order, recorded in each
  schema's `flyway_schema_history`.
- + A missing migration fails at startup instead of silently creating or skipping a column.
- + The `v1.0-demo` volume still starts (baseline), so the release 1 demo is not put at risk.
- − SQL must be written by hand for every entity change, in MySQL syntax.
- − A database that was created by the older Module 4 code (email NOT NULL, role ENUM) is also
  baselined as version 1 without being corrected (TD-03 remains).
