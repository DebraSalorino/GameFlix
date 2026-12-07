# Assumptions: 02-flyway

1. **`auth_test` keeps its Flyway history between test runs.** Flyway migrates it once; each
   integration test still empties the `users` table first. The alternative, wiping the schema
   before every run (`flyway.clean`), needs `clean-disabled=false`, which is risky if the test URL
   were ever pointed at a real schema. Logged as D-80.
2. **The validation proof is a saved transcript, not an automated test** (idea.md allows this when
   a database is needed): unit tests must not need MySQL, and only Auth has a test database.
   Logged as D-80.
3. **V1 keeps the release 1 DDL byte for byte** (engine, charset, Hibernate's foreign-key names),
   so a fresh database and a baselined release 1 database have identical tables.
