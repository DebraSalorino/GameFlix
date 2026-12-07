# Plan: 02-flyway

| Step | What | Files |
|---|---|---|
| 1 | Record row counts and table lists of the current volume (created by the release 1 build). | evidence only |
| 2 | Add `spring-boot-starter-flyway` and `flyway-mysql` to the three API poms; copy each `schema.sql` into `src/main/resources/db/migration/V1__init.sql`; set `ddl-auto=validate`, `baseline-on-migrate=true`, `baseline-version=1` with comments; auth test profile drops `create-drop` (Flyway migrates `auth_test`). Quick verify; commit. | 3 × `pom.xml`, 3 × `V1__init.sql`, 3 × `application.properties`, `auth-service/src/test/resources/application-test.properties` |
| 3 | Rebuild and start the stack on the existing volume: baseline at version 1, same row counts (AC-4). | evidence |
| 4 | Validation proof (AC-6): add a temporary `flyway_probe` field to one entity per service, start that service, save the error, remove the field. | `docs/evidence/run-02-flyway-validation.txt` |
| 5 | Fresh volume: `scripts/demo-reset.sh`; history `1, 1` in each schema; 12 games, 3 plans (AC-5). | evidence |
| 6 | Records: ADR-005, ADR-004 superseded line, ADR index, TD-01 repaid, module READMEs and root README mention Flyway, `schema.sql` headers. Full verify, review, result. | `docs/adr/*`, `docs/TECH_DEBT.md`, READMEs, `*/schema.sql` |
