# Walkthrough: how a service's tables come to exist (run 02-flyway, ADR-005)

SPEC-R2 section 3.1; REQ-MNT-002, 003. Same in auth-service, catalog-service and
subscription-service.

| Step | File | What happens |
|---|---|---|
| 1 | `pom.xml` | `spring-boot-starter-flyway` and `flyway-mysql` put Flyway on the classpath; Spring Boot then runs it automatically before the JPA layer starts. |
| 2 | `application.properties` | Flyway connects with the service's own MySQL account (`spring.datasource.*`). |
| 3 | Flyway | Looks for `flyway_schema_history` in the schema. **Empty schema:** runs every file in `src/main/resources/db/migration` in version order (`V1__init.sql` creates the release 1 tables) and records each one. **Release 1 schema (tables, no history):** `baseline-on-migrate=true` records a BASELINE at version 1 (`baseline-version=1`) and runs only files after V1. **Already migrated:** runs only files it has not recorded. |
| 4 | Hibernate (`ddl-auto=validate`) | Compares every `@Entity` field with the real columns. A missing column or table stops startup with "Schema validation: missing column [...] in table [...]" (`docs/evidence/run-02-flyway-validation.txt`). |
| 5 | `DataSeeder.run` | After startup, inserts seed rows into empty tables, as before. |

Changing the schema from now on: write a new file `V2__what_it_does.sql` (never edit a
committed one), change the entity, rebuild; regenerate the module's `schema.sql` from the
database. Evidence: `docs/evidence/run-02-flyway.txt`.
