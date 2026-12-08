# web-frontend

The GameFlix web pages (docs/SPEC.md section 8; release 2: docs/SPEC-R2.md sections 5 and 8):
Thymeleaf templates with Bootstrap 5 from the CDN. No database and no Spring Security; it calls
the three services with Spring's `RestClient`. Spring Boot 4.1.1, Java 21, port **8081**, package
`com.gameflix.web`. The only JavaScript is `static/js/heartbeat.js` (the playing page's heartbeat).

| Page | Calls |
|---|---|
| `GET /` catalog grid, search, filters, paging, favorite buttons, "Popular on GameFlix" | Catalog |
| `GET /games/{id}` detail that changes with who is looking; "Moves to {plan} on {date}" | Catalog, Subscription |
| `GET/POST /register` (with marketing consent), `GET/POST /login`, `POST /logout` | Auth |
| `GET /profiles`, `POST /profiles/{id}/select` ("Who's playing?") | Auth |
| `GET/POST /account/profiles` and its rename and delete forms | Auth (which calls Catalog) |
| `GET /favorites`, `POST /favorites/{gameId}` and `/remove`, `GET /history` | Catalog |
| `GET /plans`, `GET/POST /checkout`, `GET/POST /checkout/{id}/pay` | Subscription |
| `GET/POST /plans/{planId}/upgrade`, `POST /plans/{planId}/switch-at-renewal`, `POST /plans/pending-change/cancel` | Subscription |
| `POST /play/{gameId}`, `POST /play/sessions/{id}/heartbeat` | Subscription (which calls Catalog) |
| `GET /account` (plan, billing history, sessions, password, privacy) and its POST forms | Auth, Subscription |
| `GET/POST /account/payment`, `GET/POST /account/cancel` | Subscription |
| `POST /account/export`, `GET /exports/{downloadToken}` | Auth (which calls Catalog and Subscription) |
| `GET/POST /account/delete`, `GET/POST /account/recover` | Auth |
| `/admin`, `/admin/games/**`, `/admin/tier-schedule/**`, `/admin/accounts/**`, `/admin/audit` | Catalog, Auth, Subscription (administrators only) |

Sign-in state is two cookies, both HttpOnly, SameSite=Strict, Path=/: `gf_token` (the access
token, Max-Age 840) and `gf_refresh` (the refresh token, Max-Age 7 days), handled only by
`TokenCookie`. `RefreshInterceptor` gets a new pair from Auth when `gf_token` is gone and
`gf_refresh` is present. Any 401 from a service clears both and redirects to `/login?expired`;
any 5xx or unreachable service shows `error.html` (`ServiceErrorHandler`). While the
subscription is in GRACE every signed-in page shows the grace banner.

`AdminInterceptor` sends a signed-out visitor of an `/admin` page to sign in and anyone who is not
ADMIN to the 404 page; the services check the role again. `RateLimitInterceptor` limits `/login`
and `/register` (`RateLimiter`, in memory) and shows the 429 page "Too many attempts".
`CorrelationHeadersInterceptor` sends `X-Correlation-Id` and `X-Forwarded-For` to the services.

## Run the tests (no services needed)
```bash
./mvnw test
```
268 tests in the final run 28 verify (`docs/TEST_REPORT.md`). `./mvnw verify` also runs them;
`scripts/verify.sh quick` from the root runs all four modules. The pages are checked end to end
against the running stack by `scripts/flow-check.sh`.

## Run locally
With the three services running (see their READMEs), from the repository root:
```bash
scripts/with-env.sh web ./mvnw spring-boot:run
```
then open http://localhost:8081. Environment variables: `AUTH_BASE_URL` (default
`http://localhost:8080`), `CATALOG_BASE_URL` (`http://localhost:8082`), `SUBSCRIPTION_BASE_URL`
(`http://localhost:8083`), `RATE_LIMIT_LOGIN_PER_ACCOUNT` (default 15 per 15 minutes),
`RATE_LIMIT_LOGIN_PER_IP` (30 per 15 minutes), `RATE_LIMIT_REGISTER_PER_IP` (3 per hour);
`scripts/make-env.sh` writes 100 for each in `.env` (D-87).

## Accessibility gate (run 26)
CI job `accessibility` scans `/`, `/login`, `/register`, `/plans` and `/games/1` with axe and fails on
critical or serious violations (`scripts/a11y-gate.sh`; `docs/walkthroughs/accessibility-gate.md`).
Signed-in pages are not scanned (D-77).
