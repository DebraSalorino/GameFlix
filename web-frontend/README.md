# web-frontend

The GameFlix web pages (docs/SPEC.md section 8): Thymeleaf templates with Bootstrap 5 from the
CDN. No database and no Spring Security; it calls the three services with Spring's `RestClient`.
Spring Boot 4.1.1, Java 21, port **8081**, package `com.gameflix.web`.

| Page | Calls |
|---|---|
| `GET /` catalog grid, search, filters, paging | Catalog |
| `GET /games/{id}` detail that changes with who is looking | Catalog, Subscription |
| `GET/POST /register`, `GET/POST /login`, `POST /logout` | Auth |
| `GET /plans`, `GET/POST /checkout`, `GET/POST /checkout/{id}/pay` | Subscription |
| `POST /play/{gameId}` | Subscription (which calls Catalog) |
| `GET /account`, `POST /account/sessions/{id}/end` | Auth, Subscription |

Sign-in state is the `gf_token` cookie (HttpOnly, SameSite=Strict, Path=/, Max-Age 900), handled
only by `TokenCookie`. Any 401 from a service clears it and redirects to `/login?expired`; any 5xx
or unreachable service shows `error.html` (`ServiceErrorHandler`).

## Run the tests (no services needed)
```bash
./mvnw test
```

## Run locally
With the three services running (see their READMEs), from the repository root:
```bash
scripts/with-env.sh web ./mvnw spring-boot:run
```
then open http://localhost:8081. Environment variables: `AUTH_BASE_URL` (default
`http://localhost:8080`), `CATALOG_BASE_URL` (`http://localhost:8082`), `SUBSCRIPTION_BASE_URL`
(`http://localhost:8083`).

## Accessibility gate (run 26)
CI job `accessibility` scans `/`, `/login`, `/register`, `/plans` and `/games/1` with axe and fails on
critical or serious violations (`scripts/a11y-gate.sh`; `docs/walkthroughs/accessibility-gate.md`).
Signed-in pages are not scanned (D-77).
