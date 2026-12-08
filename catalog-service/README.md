# catalog-service

The GameFlix catalog: games, genres and each game's access rules (docs/SPEC.md section 6).
Spring Boot 4.1.1, Java 21, port **8082**, package `com.gameflix.catalog`, MySQL schema `catalog`.

| Endpoint | Access |
|---|---|
| `GET /api/v1/games?q=&genre=&tier=&region=&page=&size=` | public |
| `GET /api/v1/games/{gameId}` | public (visible games only) |
| `GET /api/v1/games/{gameId}/access-rules` | any valid token |
| `GET /api/v1/genres` | public |
| `GET /actuator/health` | public |

## Run the tests (no database needed)
```bash
./mvnw test
```

## Run the service locally
Start MySQL from the repository root (`docker compose up -d mysql`), then from the root:
```bash
scripts/with-env.sh catalog ./mvnw spring-boot:run
```
Environment variables: `SPRING_DATASOURCE_URL` (optional; default `localhost:3307/catalog`),
`MYSQL_USER`, `MYSQL_PASSWORD`, `JWT_SECRET` (the same value the Auth Service uses).

Flyway creates the tables from `src/main/resources/db/migration` (`V1__init.sql` onward) and Hibernate only validates them (ADR-005); `schema.sql` documents the result. `DataSeeder` adds 6 genres and 12
sample games to an empty database.

Since run 03 it also has the administrator-only `GET /api/v1/admin/audit?page=&size=` (its audit
log, newest first) and echoes or creates an `X-Correlation-Id` on every response.

## API contract (run 25)
`docs/api/catalog.openapi.json` lists every path and method of this service. `ApiContractTest`
fails the build when a controller and the file disagree, so change both in the same commit
(`docs/walkthroughs/api-contract.md`).
