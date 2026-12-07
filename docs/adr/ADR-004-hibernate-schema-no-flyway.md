# ADR-004: Hibernate creates the tables; `schema.sql` documents them; Flyway later

**Status:** Accepted by Debra 2026-12-03 (DECISION_LOG D-05). **Superseded by ADR-005** (2026-12-07, D-65, run 02-flyway). · **Date:** 2026-12-02

## Context
Each service owns its own MySQL schema (`auth`, `catalog`, `subscription`) and no service has a
foreign key into another's. The tables must exist when a service starts on an empty database,
and Debra must be able to explain how they are created. Flyway (versioned migrations,
REQ-MNT-002, 003) is one more tool to learn before December 8.

## Decision
- Every service uses `spring.jpa.hibernate.ddl-auto=update`: Hibernate creates missing tables from
  the `@Entity` classes at startup and never drops data.
- Each module keeps a `schema.sql` at its root (never in `resources/`, so Spring does not run it)
  holding the output of `SHOW CREATE TABLE` for its tables, as documentation.
- Enum-like values are stored as `VARCHAR(20)`, not MySQL `ENUM` (rule E-4), so new statuses need
  no schema change.
- Seed data is inserted by one `DataSeeder` (an `ApplicationRunner`) per service, which does
  nothing when its tables already hold rows.

## Consequences
- + Nothing extra to install or explain; the entity classes are the single source of the schema.
- + Each `schema.sql` matches its tables, so it can become `V1__init.sql` when Flyway is added.
- − `update` never renames or drops a column and does not change an existing column's type or
  nullability (TD-03: an old `auth` database keeps `email NOT NULL`). Schema changes are not
  versioned or reviewable (TD-01).
- − Production would use `validate` with Flyway migrations instead.
