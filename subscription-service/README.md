# subscription-service

GameFlix plans, simulated checkout, and the play access decision (docs/SPEC.md section 7).
Spring Boot 4.1.1, Java 21, port **8083**, package `com.gameflix.subscription`, MySQL schema
`subscription`. Calls the Catalog Service for each game's access rules.

| Endpoint | Access |
|---|---|
| `GET /api/v1/plans` | public (currency from the token's region if a token is sent) |
| `POST /api/v1/subscriptions/checkout` | token |
| `POST /api/v1/subscriptions/{id}/payment-confirmation` | token, owner only |
| `GET /api/v1/subscriptions/current` | token |
| `POST /api/v1/sessions` | token (runs the five-condition access decision) |
| `GET /api/v1/sessions` | token |
| `DELETE /api/v1/sessions/{id}` | token, owner only |
| `GET /actuator/health` | public |

## Run the tests (no database needed)
```bash
./mvnw test
```

## Run the service locally
Start MySQL from the repository root (`docker compose up -d mysql`) and the Catalog Service,
then from the root:
```bash
scripts/with-env.sh subscription ./mvnw spring-boot:run
```
Environment variables: `SPRING_DATASOURCE_URL` (optional; default `localhost:3307/subscription`),
`MYSQL_USER`, `MYSQL_PASSWORD`, `JWT_SECRET` (same as Auth), `CATALOG_BASE_URL` (default
`http://localhost:8082`), `SESSION_STALE_SECONDS` (default 180).

Flyway creates the tables from `src/main/resources/db/migration` (`V1__init.sql` onward) and
Hibernate only validates them (ADR-005); `schema.sql` documents the result. `DataSeeder` adds the
three plans and the region currencies to an empty database.

Since run 03 it also has the administrator-only `GET /api/v1/admin/audit?page=&size=` (its audit
log, newest first) and echoes or creates an `X-Correlation-Id` on every response.

## API contract (run 25)
`docs/api/subscription.openapi.json` lists every path and method of this service. `ApiContractTest`
fails the build when a controller and the file disagree, so change both in the same commit
(`docs/walkthroughs/api-contract.md`).
