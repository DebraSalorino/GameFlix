# Spec: 02-flyway

SPEC-R2 section 3.1; REQ-MNT-002, 003; repays TD-01. Every criterion traces to `idea.md`.

| # | Acceptance criterion | Traces to |
|---|---|---|
| AC-1 | `auth-service`, `catalog-service` and `subscription-service` each depend on `spring-boot-starter-flyway` and `org.flywaydb:flyway-mysql` (versions from Spring Boot 4.1.1's BOM; no explicit version). `web-frontend` does not. | Behavior 1; Constraints; Out of scope |
| AC-2 | Each of the three has `src/main/resources/db/migration/V1__init.sql` whose tables, columns, keys and constraints equal that module's `schema.sql`. | Behavior 1 |
| AC-3 | Each of the three sets `spring.jpa.hibernate.ddl-auto=validate`, `spring.flyway.baseline-on-migrate=true` and `spring.flyway.baseline-version=1`, each with a comment. No `ddl-auto=update` remains in `*/src/main` (and no `create-drop` in the auth test profile). | Behavior 2; Done when 5 |
| AC-4 | Existing volume (tables created by the `v1.0-demo` build): each service starts, `flyway_schema_history` holds version 1 marked successful (a baseline), and the row counts of `auth.users`, `catalog.game` and `subscription.plan` are the same before and after. | Behavior 4; Done when 3 |
| AC-5 | Fresh volume (after `scripts/demo-reset.sh`): `SELECT version, success FROM flyway_schema_history` returns `1, 1` in each of `auth`, `catalog` and `subscription`; 12 games and 3 plans exist. | Behavior 3; Done when 2 |
| AC-6 | Proof that validation works: with a field added to an entity and no migration, each service refuses to start with a schema-validation error naming the missing column. Kept as a saved transcript in `docs/evidence/` (it needs a database); the field is not left in. | Failure case; Done when 4 |
| AC-7 | The auth integration tests migrate `auth_test` with Flyway (no `create-drop`) and all 54 tests still pass; unit tests of the other modules still need no MySQL. | Behavior 6; Constraints |
| AC-8 | `docs/TECH_DEBT.md` marks TD-01 repaid; `docs/adr/ADR-005-flyway-migrations.md` exists; `ADR-004` says "Superseded by ADR-005" (and the ADR index agrees). | Constraints; Done when 6 |
| AC-9 | `scripts/verify.sh` (full) passes. | Done when 1 |
| AC-10 | No new table or column and no seed change: the migrated schema equals the release 1 schema. | Out of scope |
