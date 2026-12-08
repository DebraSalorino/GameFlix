# catalog-service

The GameFlix catalog: games, genres and each game's access rules (docs/SPEC.md section 6;
release 2: docs/SPEC-R2.md section 6). Spring Boot 4.1.1, Java 21, port **8082**, package
`com.gameflix.catalog`, MySQL schema `catalog`. It calls no other service.

| Endpoint | Access |
|---|---|
| `GET /api/v1/games?q=&genre=&tier=&region=&page=&size=` | public (typo-tolerant prefix search, best match first; run 12) |
| `GET /api/v1/games/{gameId}` | public (visible games only; `upcomingTierChange` when a tier change is scheduled) |
| `GET /api/v1/games/popular` | public (up to four games; run 14) |
| `GET /api/v1/games/{gameId}/access-rules` | any valid token (tier from the tier schedule; run 11) |
| `GET /api/v1/genres` | public |
| `GET /api/v1/favorites`, `PUT` and `DELETE /api/v1/favorites/{gameId}` | token with a selected profile (run 13) |
| `GET` and `POST /api/v1/play-history` | token with a selected profile (Subscription posts a play; run 14) |
| `DELETE /api/v1/profiles/{profileId}/library` | token (Auth, when a profile is deleted) |
| `GET /api/v1/me/export` | token (Auth, for a data export; run 23) |
| `DELETE /api/v1/internal/users/{userId}/data` | SERVICE token only (Auth's account-deletion job; run 24) |
| `/api/v1/admin/games/**`, `/api/v1/admin/tier-schedule/{entryId}` | ADMIN (create, edit, publish, archive, delist, tier schedule; run 20) |
| `GET /api/v1/admin/audit?page=&size=` | ADMIN (this service's audit log, newest first; run 03) |
| `GET /actuator/health` | public |

The full list, with request and response shapes, is `docs/api/catalog.openapi.json`. Every
response echoes or creates an `X-Correlation-Id`.

## Run the tests (no database needed)
```bash
./mvnw test
```
212 tests after run 29 (`docs/TEST_REPORT.md`). `./mvnw verify` also runs them;
`scripts/verify.sh quick` from the root runs all four modules.

## Run the service locally
Start MySQL from the repository root (`docker compose up -d mysql`), then from the root:
```bash
scripts/with-env.sh catalog ./mvnw spring-boot:run
```
Environment variables: `SPRING_DATASOURCE_URL` (optional; default `localhost:3307/catalog`),
`MYSQL_USER`, `MYSQL_PASSWORD`, `JWT_SECRET` (the same value the Auth Service uses),
`JWT_KEY_ID` (default `k1`), and during a key rotation only `JWT_PREVIOUS_SECRET` and
`JWT_PREVIOUS_KEY_ID` (`docs/RUNBOOK.md`).

Flyway creates the tables from `src/main/resources/db/migration` (`V1__init.sql` onward) and Hibernate only validates them (ADR-005); `schema.sql` documents the result. `DataSeeder` reads
`src/main/resources/seed/games.json` (run 31, D-115) and adds its 11 genres and 100 invented games
to an empty database, each with a tier-schedule entry; three games also get a scheduled tier
change ("Hollow Crown of Vael" moves to tier 2 ten days after the first start). A database seeded
before run 31 keeps its 12 games until `scripts/demo-reset.sh`.

## API contract (run 25)
`docs/api/catalog.openapi.json` lists every path and method of this service. `ApiContractTest`
fails the build when a controller and the file disagree, so change both in the same commit
(`docs/walkthroughs/api-contract.md`).
