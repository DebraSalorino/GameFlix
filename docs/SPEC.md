> **Release 2:** this file specifies release 1 (built, tag `v1.0-demo`). Release 2 is specified in `docs/SPEC-R2.md`, which wins where the two disagree.

# SPEC: GameFlix (final build, December 1 to 8, 2026)

Author: Debra Salorino · HCDD 412 · Final video due Tue Dec 8, 2026, 10:59 pm
This is the build specification. Claude Code builds from it; Debra reviews against it.
Working rules are in `CLAUDE.md`. Sources: the course assignment pages, then Debra's SRS, user
stories, architecture, endpoint and ERD documents.

GameFlix is the access-control layer of a game subscription service. It decides who may play
which game. It does not stream or deliver games.

---

## 1. Assignment requirements (these outrank everything else)

| ID | Requirement | Source |
|---|---|---|
| A-01 | A GameFlix frontend and backend working together | Final video |
| A-02 | At least 3 working features, traceable to the SRS and user stories | Final video |
| A-03 | The demo shows the API layer, the authentication flow, and one error or edge case handled gracefully | Module 6 lecture |
| A-05 | JUnit 5 service-layer tests with Mockito, 3 or more, one edge case | Backend Test |
| A-06 | Spring Boot, Maven, Java 21, Spring Data JPA over MySQL, Thymeleaf | Project information |
| A-07 | Auth: adaptive password hash, signed JWT with `exp`, externalized secrets, generic login failure, CORS to a named origin | Module 4 (done) |
| A-08 | Frontend sends `Authorization: Bearer`, redirects to login on 401, shows a graceful error on 5xx | Module 4 lecture |
| A-09 | App and MySQL in separate containers with Compose, health-checked start, named volume, untracked `.env`, non-root image | Module 5 |
| A-10 | GitHub Actions builds, tests and builds images on every push to `main` | Module 5 |
| A-11 | CycloneDX SBOM from each built image (Syft), archived; build fails on a CRITICAL Trivy finding | Module 5 |
| A-12 | README (clone to running in under 10 minutes, environment variables, known limitations), 2 or more ADRs in `docs/adr/`, a test report, an AI disclosure | Module 6 lecture |
| A-14 | No code Debra cannot explain | Course rule |

## 2. Scope

**Build (Must):**

| ID | Item | Component |
|---|---|---|
| M-01 | Register and sign in (existing `/api/auth` paths), plus `region` on the account and in the token | auth-service, web-frontend |
| M-02 | Legacy `POST /register` and `POST /login` with the exact course response bodies | auth-service |
| M-03 | Browse, search and filter the catalog; game detail page that changes with who is looking | catalog-service, web-frontend |
| M-04 | Plans and prices by region; simulated checkout with the withdrawal acknowledgement | subscription-service, web-frontend |
| M-05 | Play request with the five-condition access decision and reason codes | subscription-service, catalog-service |
| M-06 | List and end active play sessions | subscription-service, web-frontend |
| M-07 | Seed data: 3 plans, 3 regions, genres, 12 sample games, one administrator account | all services |
| M-08 | Full stack in Docker Compose; CI with tests, SBOM and Trivy gate | repository |
| M-09 | Mockito service tests in every service | all services |

**Not built now, planned for later** (section 11 says how the build stays ready for them).
Record each in `docs/KNOWN_LIMITATIONS.md` with its SRS numbers: email
verification and all email, account lockout, refresh tokens, password reset and change, rate
limiting, profiles and profile selection, favorites, play history, Stripe, renewal and grace
period, plan changes, cancellation, tier schedules (a game has one fixed tier), administrator
screens, entitlement overrides, audit log, data export and deletion, marketing consent, HTTPS,
signing-key rotation, typo-tolerant search, entitlement cache, session heartbeat endpoint,
Flyway, OpenAPI contract tests, accessibility CI gate, performance targets.

## 3. Repository layout

```
gameflix/
  CLAUDE.md  README.md  DECISION_LOG.md  PROMPT_JOURNAL.md  CHANGELOG.md
  compose.yaml  .env.example  .gitignore
  .github/workflows/ci.yml
  docker/mysql-init/01-schemas.sh
  docs/  SPEC.md  adr/  walkthroughs/  evidence/  TECH_DEBT.md  KNOWN_LIMITATIONS.md  VERIFICATION.md
  auth-service/           (copied from ../gameflix-auth-service, then changed per section 5)
  catalog-service/
  subscription-service/
  web-frontend/
```

Each of the four modules is its own Maven project with its own `pom.xml`, Maven wrapper,
`Dockerfile`, `schema.sql` (documentation only, at the module root, never in `resources/`) and
`README.md`. There is no parent pom.

| Component | Port | Base package | MySQL schema |
|---|---|---|---|
| auth-service | 8080 | `com.gameflix.auth` | `auth` |
| web-frontend | 8081 | `com.gameflix.web` | none |
| catalog-service | 8082 | `com.gameflix.catalog` | `catalog` |
| subscription-service | 8083 | `com.gameflix.subscription` | `subscription` |
| mysql 8.0 | 3307 on the host, 3306 inside Compose | | all three |

## 4. Rules for every service

- Spring Boot 4.1.1, Java 21. Dependencies for the three API services: webmvc, security,
  oauth2-resource-server, data-jpa, mysql, validation, actuator. The frontend: webmvc, thymeleaf,
  actuator. No DevTools.
- `spring.jpa.hibernate.ddl-auto=update`. Each service reads `SPRING_DATASOURCE_URL`,
  `MYSQL_USER`, `MYSQL_PASSWORD` from the environment with local defaults for the URL only.
- Stateless: `SessionCreationPolicy.STATELESS`, CSRF disabled (the token travels in the
  `Authorization` header), no form login, no HTTP Basic.
- **Token check.** Catalog and Subscription are OAuth2 resource servers with a `JwtDecoder` built
  from the shared `JWT_SECRET` (HS256, Base64, at least 32 bytes; the app refuses to start
  without it). They validate signature, `exp` and `iss` = `gameflix-auth`. They never call Auth.
- **Token claims:** `iss`, `sub` (user id as a string), `role` (USER or ADMIN), `region` (US, EU
  or UK), `iat`, `exp` (`iat` + 900). Nothing else.
- Error bodies are `{"message":"..."}`. Validation failures are 400 with
  `{"message":"Invalid input","errors":{"field":"reason"}}`. No stack traces or exception
  messages in responses. One `GlobalExceptionHandler` per service.
- Validate all input with Bean Validation on request records.
- Expose only `/actuator/health`, without authentication.
- Never return a JPA entity from a controller; use response records.
- Never log passwords, hashes, tokens or request bodies.
- Seed data is inserted by one `DataSeeder` class per service (an `ApplicationRunner`) that
  does nothing when the tables already hold rows.

## 5. auth-service

Start from a copy of `../gameflix-auth-service` (source, tests, pom, Dockerfile). Keep its 12
integration tests and the 5 tests in `AuthServiceTest` passing; update them where behaviour
below changes.

### Changes to the existing paths

| Endpoint | Change |
|---|---|
| `POST /api/auth/register` | Accepts optional `region` (`US`, `EU`, `UK`; default `US`; anything else is 400). Response adds `region`. |
| `POST /api/auth/login` | The token now carries `region`. |
| `GET /api/users/me` | Response adds `region`. |

Schema: add `users.region VARCHAR(2) NOT NULL DEFAULT 'US'`. Make `users.email` nullable
(legacy accounts have none; MySQL allows many NULLs under a unique key).

Administrator: at startup, if `ADMIN_EMAIL` and `ADMIN_PASSWORD` are both set and no user has
that email, create one with role ADMIN and username `admin`.

### Legacy endpoints (M-02, SRS REQ-ACC-012 to 016)

Exact bodies. No token is returned by either. They are public.

| Endpoint | Request | Result |
|---|---|---|
| `POST /register` | `{"username","password"}` | **200** `{"message":"User registered successfully"}`. Creates a user with no email, region `US`, role USER, password hashed as usual. |
| | username already exists (any letter case) | **409** `{"message":"Username already exists"}` |
| | username not matching `^[A-Za-z0-9][A-Za-z0-9_-]{2,29}$`, or password shorter than 12 or longer than 64 | **400** `{"message":"Invalid input","errors":{...}}` |
| `POST /login` | `{"username","password"}` matching an account | **200** `{"message":"Login successful"}` |
| | anything else | **401** `{"message":"Invalid username or password"}` |

- Put them in one new class, `LegacyAuthController`, with a class comment saying this contract
  is imposed by the course and that the 409 deliberately reveals that a username is taken.
- Add `findByUsername` to `UserRepository`. Legacy login runs exactly one password comparison,
  against the dummy hash when the username is unknown, as the existing login does.
- The 409 comes from the `uk_users_username` constraint through `GlobalExceptionHandler`, with
  the message chosen by which endpoint was called. Do not add an "exists?" pre-check.
- Tests: add the four legacy cases to the integration tests and two Mockito tests to
  `AuthServiceTest`.

## 6. catalog-service (M-03, M-07)

### Tables

| Table | Columns |
|---|---|
| `game` | id, title, slug (unique), short_description, long_description (TEXT), publisher, developer, release_date, cover_image (URL), tier_rank (1 to 3), status (DRAFT, PUBLISHED, ARCHIVED), license_start, license_end |
| `genre` | id, name (unique) |
| `game_genre` | game_id, genre_id (composite key) |
| `game_region` | game_id, region_code (composite key) |

`Game` has `@ManyToMany` to `Genre` and an `@ElementCollection` of region codes. Publisher and
developer are plain strings (the ERD has a `company` table; record the difference in
`TECH_DEBT.md`). Cover images are placeholder URLs; no image files are stored.

### Endpoints

| Endpoint | Access | Behaviour | Returns |
|---|---|---|---|
| `GET /api/v1/games` | public | Optional `q` (title contains, case-insensitive), `genre` (name), `tier` (1 to 3; shows games whose tier is that value or lower, D-64), `region` (code), `page` (default 0), `size` (default 12, max 48). Only visible games. Newest `release_date` first. | 200 `{"content":[summary],"page","size","totalElements","totalPages"}`; summary = gameId, title, shortDescription, coverImage, genres, tierRequired, leavingSoon |
| `GET /api/v1/games/{gameId}` | public | Visible games only | 200 summary fields plus longDescription, publisher, developer, releaseDate, permittedRegions; 404 `{"message":"Game not found"}` |
| `GET /api/v1/games/{gameId}/access-rules` | any valid token | Returns the rules for any PUBLISHED game, whether or not it is inside its licensing window; a game that is not PUBLISHED is 404 (D-63) | 200 `{"gameId","title","tierRank","licenseStart","licenseEnd","permittedRegions"}`; 404; 401 |
| `GET /api/v1/genres` | public | All genre names, A to Z | 200 array of strings |

### `GameService` rules (the logic the tests exercise)

Inject a `java.time.Clock` bean so tests can fix "now".
1. **Visible:** status is PUBLISHED and `license_start` <= now < `license_end`.
2. **Leaving soon:** visible and `license_end` is within the next 14 days.
3. **Search:** apply the filters above; a blank `q` means no title filter.

Tests (`GameServiceTest`, Mockito, repository mocked): visible game is returned; DRAFT game is
hidden; game before `license_start` is hidden; game past `license_end` is hidden; leaving-soon
true at 13 days and false at 15; unknown id throws the not-found exception (edge case).

### Seed data

Genres: Action, Adventure, RPG, Strategy, Puzzle, Sports. Twelve games with invented titles (do
not use real game names). They must include: at least 3 games at each tier; one game with
`license_end` 7 days after startup (leaving soon); one game with `license_start` 30 days ahead
(hidden); one DRAFT game; one game permitted only in `US`; the rest permitted in US, EU and UK.

## 7. subscription-service (M-04, M-05, M-06, M-07)

### Tables

| Table | Columns |
|---|---|
| `plan` | id, name (unique), tier_rank, concurrent_sessions, monthly_price, annual_price |
| `region_currency` | region_code (key), currency_code |
| `subscription` | id, user_id, plan_id, billing_interval (MONTHLY, ANNUAL), status (PENDING, ACTIVE, EXPIRED), currency_code, withdrawal_acknowledged_at, policy_version, created_at, period_end |
| `play_session` | id, user_id, game_id, game_title, started_at, last_seen_at, ended_at (nullable) |

`user_id` and `game_id` are plain numbers with no foreign key; they belong to other services.

Seed: Essential (rank 1, 1 session, 9.99, 99.99), Premium (rank 2, 2 sessions, 14.99, 149.99),
Ultimate (rank 3, 3 sessions, 19.99, 199.99). Regions: US to USD, EU to EUR, UK to GBP. The same
numbers apply in every currency; there is no conversion.

### Endpoints

| Endpoint | Access | Behaviour | Returns |
|---|---|---|---|
| `GET /api/v1/plans` | public | Currency from the token's `region` when a valid token is sent, otherwise USD | 200 array of planId, name, tierRank, monthlyPrice, annualPrice, currency, concurrentSessions |
| `POST /api/v1/subscriptions/checkout` | token | Body `{"planId","interval","withdrawalAcknowledged"}`. Creates a PENDING subscription, storing the acknowledgement time and `policy_version` "2026-12". An older PENDING subscription of the same user is deleted first. | 201 `{"subscriptionId","status":"PENDING","checkoutUrl":"/checkout/{subscriptionId}/pay"}`; 400 `{"message":"You must accept the withdrawal acknowledgement"}`; 404 unknown plan; 409 `{"message":"You already have an active subscription"}` |
| `POST /api/v1/subscriptions/{subscriptionId}/payment-confirmation` | token, owner only | Body `{"outcome":"PAID"}` or `"DECLINED"`. PAID: status ACTIVE, `period_end` = now + 1 month or 1 year. DECLINED: the PENDING row is deleted. This stands in for the Stripe webhook. | 200 `{"subscriptionId","status"}` for PAID; 200 `{"status":"DECLINED"}`; 403 not the owner; 409 not PENDING |
| `GET /api/v1/subscriptions/current` | token | The user's ACTIVE subscription whose `period_end` is ahead | 200 `{"subscriptionId","planName","tierRank","status","interval","currency","periodEnd","concurrentSessions"}`; 404 `{"message":"No active subscription"}` |
| `POST /api/v1/sessions` | token | Body `{"gameId"}`. Runs the access decision. | 201 `{"sessionId","gameId","gameTitle","startedAt"}`; 403 `{"reasonCode","message"}`; 404 unknown game; 503 `{"message":"GameFlix cannot check access right now. Please try again."}` |
| `GET /api/v1/sessions` | token | The user's active sessions, newest first | 200 array of sessionId, gameId, gameTitle, startedAt, lastSeenAt |
| `DELETE /api/v1/sessions/{sessionId}` | token, owner only | Sets `ended_at` | 204; 403; 404 |

### Access decision (`EntitlementService`)

A session is **active** when `ended_at` is null and `last_seen_at` is within the last 180
seconds (there is no heartbeat endpoint, so a session expires 180 seconds after it starts unless
ended sooner; record this in `KNOWN_LIMITATIONS.md`). Make the 180 a property,
`gameflix.session.stale-seconds`, so the demo can raise it.

Fetch the game's access rules from Catalog with `CatalogClient` (a small class using Spring's
`RestClient`, base URL from `CATALOG_BASE_URL`, forwarding the caller's `Authorization` header).
Then check in this order and stop at the first failure:

| # | Passes when | reasonCode | message |
|---|---|---|---|
| 1 | The user has an ACTIVE subscription with `period_end` ahead | `NO_SUBSCRIPTION` | Subscribe to play this game. |
| 2 | The plan's `tier_rank` >= the game's `tierRank` | `TIER_TOO_LOW` | This game is included with {required plan name}. Upgrade to play. |
| 3 | `licenseStart` <= now < `licenseEnd` | `LICENSE_EXPIRED` | This game has left the GameFlix catalog. |
| 4 | The token's `region` is in `permittedRegions` | `REGION_BLOCKED` | This game isn't available in your region. |
| 5 | The user's active sessions < the plan's `concurrent_sessions` | `SESSION_LIMIT` | 1 session: "Your plan allows 1 person playing at a time. End another session to continue." More: "Your plan allows {n} people playing at once. End another session to continue." |

All pass: create the session and return 201. If Catalog returns 404, return 404. If Catalog
cannot be reached or returns 5xx, return 503 and create nothing. **Never grant on missing
information.**

Tests (`EntitlementServiceTest`, Mockito; repositories and `CatalogClient` mocked; fixed
`Clock`): one test per reason code, one for the grant, one for Catalog unreachable (edge case),
one showing a stale session does not count toward the limit.
`SubscriptionServiceTest`: checkout without the acknowledgement is refused; PAID activates and
sets the period end; DECLINED deletes; a second checkout while ACTIVE is 409.

## 8. web-frontend (M-01, M-03 to M-06)

Thymeleaf, Bootstrap 5 from the CDN, no database, no Spring Security. It calls the three
services with `RestClient` (base URLs from `AUTH_BASE_URL`, `CATALOG_BASE_URL`,
`SUBSCRIPTION_BASE_URL`). One client class per service.

**Sign-in state.** After a successful login the frontend puts the access token in a cookie named
`gf_token`: HttpOnly, SameSite=Strict, Path=/, Max-Age 900. On each request it reads the cookie
and, when present, sends `Authorization: Bearer <token>` to the services. It reads `role` and
`region` for display by calling `GET /api/users/me`, not by decoding the token itself.
**Any 401 from a service** clears the cookie and redirects to `/login?expired`. **Any 5xx or
connection failure** renders `error.html` with a plain message and a link home. Do this in one
`@ControllerAdvice`.

| Page | Shows | Calls |
|---|---|---|
| `GET /` | Catalog grid; search box; genre, tier and region filters; paging; when nothing matches: "No games matched", the active filters, and a "Clear filters" link | Catalog |
| `GET /games/{id}` | Detail. Not signed in: tier requirement and a Register button. Signed in, no plan: a Subscribe button. Plan covers the tier: "Included in your plan" and a Play button. Plan too low: "Upgrade to {plan} to play" and a link to plans. "Leaving soon" badge when set. | Catalog, Subscription |
| `GET/POST /register` | Username, email, password, region select. Field-level error text from the 400 body; the 409 message. Success goes to `/login?registered`. | Auth |
| `GET/POST /login`, `POST /logout` | Email and password. The generic 401 message. Logout clears the cookie. | Auth |
| `GET /plans` | Three plans, monthly and annual prices in the account's currency, a Choose button each | Subscription |
| `GET/POST /checkout` | Chosen plan and interval; the unchecked acknowledgement checkbox with this exact text: "I request that GameFlix begin providing service immediately. I understand that I lose my 14-day right of withdrawal once the service begins."; the 400 message when unticked | Subscription |
| `GET /checkout/{id}/pay`, `POST` | Simulated payment page, clearly labelled "Simulated payment. No card is charged.", with Pay and Decline buttons | Subscription |
| `POST /play/{gameId}` | Granted: "Now playing {title}" and an End session button. Denied: the message for the reason code, with a link that fits it (plans for NO_SUBSCRIPTION and TIER_TOO_LOW, account for SESSION_LIMIT). | Subscription |
| `GET /account`, `POST /account/sessions/{id}/end` | Username, email, region, plan and period end, and a table of active sessions with an End button each | Auth, Subscription |
| `error.html` | Plain message for 5xx or an unreachable service | none |

Pages that need sign-in redirect to `/login` when the cookie is missing. Every page uses
semantic landmarks (`header`, `nav`, `main`, `footer`), labels tied to inputs, and error text
next to the field it belongs to.

## 9. Infrastructure (M-08)

- **`compose.yaml`:** services `mysql`, `auth-service`, `catalog-service`,
  `subscription-service`, `web-frontend` on one network. MySQL has a named volume and the same
  health check as the auth repository. Each API service waits for `mysql` to be healthy; the
  frontend waits for the three services. `docker/mysql-init/01-schemas.sh` creates the three
  schemas and one MySQL user per service from environment variables (it runs only on an empty
  volume).
- **`.env.example`:** `MYSQL_ROOT_PASSWORD`, `AUTH_DB_PASSWORD`, `CATALOG_DB_PASSWORD`,
  `SUBSCRIPTION_DB_PASSWORD`, `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, host ports.
- **Dockerfiles:** same pattern as the auth repository: `eclipse-temurin:21-jre-alpine`,
  non-root user 10001, copy `target/*.jar`.
- **`ci.yml`:** on push and pull request to `main`. A matrix over the four modules: set up Java
  21, `./mvnw -B clean verify`, upload test reports, build the image tagged with the commit
  hash, generate a CycloneDX SBOM with Syft, upload it as an artifact, run Trivy with
  `--severity CRITICAL --exit-code 1`. Keep `permissions: contents: read` and pin every action
  to a full commit hash with its release in a comment. Unit tests must not need MySQL; the auth
  integration tests keep their MySQL service container.

## 10. Phases and gates

| Phase | Day | Build | Gate (Debra confirms) |
|---|---|---|---|
| 0 Setup | Tue Dec 1 | Repository skeleton, records, `auth-service` copied in, its 17 tests passing | `./mvnw test` green in `auth-service/` |
| 1 Auth | Tue Dec 1 | Section 5 | New tests pass; a token in the JWT debugger shows `region`; the four legacy responses match byte for byte with curl |
| 2 Catalog | Wed Dec 2 | Section 6 | Tests pass without MySQL; `GET /api/v1/games?q=` returns seeded games |
| 3 Subscription | Thu Dec 3 | Section 7 | Each of the five reason codes produced with curl; a grant returns 201; Catalog stopped returns 503 |
| 4 Frontend | Fri Dec 4 | Section 8 | Register, sign in, browse, subscribe and play in the browser |
| 5 Stack and pipeline | Sat Dec 5 | Section 9 | `docker compose up` from a clean clone works; CI run is green; SBOM artifact exists. **Feature freeze.** |
| 6 Documents | Sun Dec 6 | README, 2 or more ADRs, test report, known limitations, technical debt, verification notes | A clean clone runs by the README alone in under 10 minutes |
| 7 Demo | Mon Dec 7 | Fixes only. (`demo-reset.sh`, which recreates the volume and seeds, is built in phase 5.) | Demo rehearsed and recorded; submitted by Tue Dec 8, 10:59 pm |

If a phase runs over, cut in this order: region filter on the catalog page, paging, the
REGION_BLOCKED demo case (keep the code). Never cut the 401 redirect, the error page, or tests.

## 11. Built to extend

Everything in the "Not built" list is planned for later. Do not build any of it now, and do
not add unused columns, classes or parameters for it. Instead, follow these eight rules, which
cost almost nothing today and keep each later addition from forcing a rewrite. Each rule names
what it protects.

| # | Rule for this build | Later addition it keeps cheap |
|---|---|---|
| E-1 | In each service, read the token's claims in exactly one place: a small `CurrentUser` record (userId, role, region) built from the `Jwt` by one method. Controllers and services take a `CurrentUser`, never a raw `Jwt`. | Profiles: adding `profileId` is one field and one line per service. |
| E-2 | Code never reads `game.getTierRank()` directly outside `GameService`. Everything asks `GameService.currentTierRank(game, now)`, which today returns the stored value. | Tier schedules: only that one method changes. |
| E-3 | `EntitlementService` puts each of the five conditions in its own private method. The subscription condition is `grantsAccess(subscription, now)`. | Grace period, cancellation and plan changes: new statuses change one method. |
| E-4 | Store every status and enum-like value as `VARCHAR` (`@Enumerated(EnumType.STRING)` with `columnDefinition = "VARCHAR(20)"`), not a MySQL `ENUM`. | New subscription and game statuses need no schema change. |
| E-5 | Payment confirmation is one service method, `SubscriptionService.confirmPayment(subscriptionId, outcome)`. The simulated-payment controller is a thin caller of it. | Stripe: the webhook controller calls the same method. |
| E-6 | `play_session.last_seen_at` is set when the session starts, and the active-session rule reads only that column. | Heartbeat: one new endpoint that updates the column. |
| E-7 | In Catalog and Subscription security, restrict `/api/v1/admin/**` to role ADMIN now, with one test that a USER token gets 403. No admin endpoints exist yet. | Administrator screens: endpoints drop into a path that is already protected. |
| E-8 | In the frontend, all cookie and token handling lives in one class, `TokenCookie`. | Refresh tokens: only that class and the 401 handler change. |

Three things are already true and must stay true: every new endpoint is under `/api/v1/`; no
service has a foreign key into another service's schema; and each module's `schema.sql` matches
its tables, so it can become the first Flyway migration.

`docs/KNOWN_LIMITATIONS.md` has four columns: the feature, its SRS numbers, why it was
deferred, and how it would be added (naming the E-rule that prepares for it, where one does).
That file is the roadmap for the final video's "future ideas" and for the maintenance plan.

## 12. Traceability

| Item | Assignment | SRS | User story criteria |
|---|---|---|---|
| M-01 | A-02, A-03, A-07 | REQ-ACC-006, 008, 011, 021, 022; REQ-SEC-001, 002, 012, 014 | AC-1.1 (no email verification), 1.4, 1.5, 1.8 (access token only), 1.9 |
| M-02 | A-07 | REQ-ACC-012 to 016 | AC-1.6 |
| M-03 | A-02 | REQ-CAT-001, 004 to 006, 009 to 011, 014, 017 to 021 | AC-2.1, 2.3 to 2.10 |
| M-04 | A-02 | REQ-SUB-001 to 008, 011 to 016 | AC-3.1, 3.2, 3.4 to 3.7 |
| M-05 | A-02, A-03 | REQ-ENT-001 to 014, 027; REQ-SEC-015 | AC-4.1, 4.5 to 4.10 |
| M-06 | A-03 | REQ-ENT-018, 022 to 024 | AC-4.11, 4.13 |
| M-08 | A-09, A-10, A-11 | REQ-CMP-011, 017; REQ-SEC-012 | none |
| M-09 | A-05 | REQ-MNT-001 (reported, not enforced) | none |

SRS corrections used here: REQ-SUB-004 annual Ultimate is 199.99; REQ-SUB-015 means PENDING
becomes ACTIVE; REQ-ENT-004 is the licensing-window condition.
