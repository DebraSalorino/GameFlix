# Architecture

Only what the plan has settled. Detail is in `docs/SPEC.md` (release 1) and `docs/SPEC-R2.md`
(release 2).

## Components
| Component | Port | Owns | Calls |
|---|---|---|---|
| web-frontend | 8081 | Pages, the sign-in cookies, rate limits | Auth, Catalog, Subscription |
| auth-service | 8080 | Accounts, passwords, profiles, tokens, exports, deletion | Catalog and Subscription (release 2 only: profile deletion, export, deletion) |
| catalog-service | 8082 | Games, tiers, licensing, search, favorites, play history | nobody |
| subscription-service | 8083 | Plans, subscriptions, invoices, the access decision, sessions | Catalog (access rules, play history) |
| mysql 8.0 | 3307 on the host | Three schemas, one MySQL user per service | |

Four separate Maven projects, no parent pom. One Compose file. One CI workflow.

## Hard constraints
- **Course stack (A-06):** Spring Boot 4.1.1, Java 21, Maven wrapper, Spring Data JPA over
  MySQL, Thymeleaf. Registration and login are a separate service.
- **Graded paths never change:** `POST /api/auth/register`, `POST /api/auth/login`,
  `GET /api/users/me`, and the legacy `POST /register` and `POST /login` with their exact
  response bodies. Adding fields to a response is allowed; renaming or removing is not.
- **Every new endpoint is under `/api/v1/`.** Administrator endpoints are under
  `/api/v1/admin/` (role ADMIN). Service-only endpoints are under `/api/v1/internal/` (role
  SERVICE).
- **Database per service.** No service reads another's tables, and no foreign key crosses a
  schema. `user_id`, `profile_id` and `game_id` from other services are plain numbers.
- **Tokens.** Auth signs an HS256 JWT with the shared `JWT_SECRET`; Catalog and Subscription
  verify signature, `exp` and `iss` = `gameflix-auth` themselves and never call Auth (ADR-001).
  Access tokens live 15 minutes. Each service reads claims in one `CurrentUser` record (E-1).
- **Fail closed.** The access decision never grants on missing information. Catalog
  unreachable with nothing cached is 503 and no session.
- **The access decision** has five conditions in a fixed order, each a private method in
  `EntitlementService`, each with a reason code and exact message (SPEC.md section 7).
- **Schema.** Release 1 tables were created by Hibernate. From release 2 every schema change is
  a Flyway migration and `ddl-auto=validate` (SPEC-R2 section 3.1).
- **Payments are simulated** (ADR-002). No card data, no Stripe.
- **Sign-in state** lives in HttpOnly, SameSite=Strict cookies handled only by `TokenCookie`
  (E-8). No `Secure` flag while there is no HTTPS (D-49).
- **Errors.** Bodies are `{"message":"..."}`; validation is 400 with
  `{"message":"Invalid input","errors":{...}}`. No stack traces. One `GlobalExceptionHandler`
  per service.
- **Time.** Every time-based rule takes its "now" from an injected `java.time.Clock`, so tests
  fix the time. Scheduled jobs are thin callers of a service method that takes `now`.
- **Unit tests need no MySQL.** Only the auth integration tests use the database (`auth_test`).
- **Extension points** E-1 to E-8 (SPEC.md section 11) are where release 2 features plug in.
