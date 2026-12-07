# GameFlix

GameFlix is the access-control layer of a game subscription service: it decides **who may play
which game**. It does not stream games. HCDD 412 (Penn State) final project by Debra Salorino.

Four Spring Boot 4.1.1 applications (Java 21) and one MySQL 8.0 database, run together with
Docker Compose:

| Component | Port | What it does |
|---|---|---|
| `web-frontend` | 8081 | Thymeleaf web pages; the only part a person uses |
| `auth-service` | 8080 | Register, sign in, signed JWT with `role` and `region`; legacy `/register` and `/login` |
| `catalog-service` | 8082 | Games, genres, search and filters; each game's access rules |
| `subscription-service` | 8083 | Plans, simulated checkout, and the play access decision with reason codes |
| `mysql` | 3307 on your Mac | One schema and one database account per service |

```
Browser ──► web-frontend ──► auth-service ─────────► MySQL (auth)
                        ├──► catalog-service ───────► MySQL (catalog)
                        └──► subscription-service ──► MySQL (subscription)
                                     └──► catalog-service (access rules, same token)
```
Catalog and Subscription check each token themselves with the shared `JWT_SECRET`; they never
call Auth (`docs/adr/ADR-001-self-verified-tokens.md`).

## From clone to running (about 10 minutes)

**You need:** Git, Docker Desktop (running), and a JDK 21 or newer (`java -version`). Ports 3307
and 8080 to 8083 must be free.

```bash
# 1. Get the code
git clone https://github.com/DebraSalorino/GameFlix.git
cd GameFlix

# 2. Create .env with random secrets (never committed; nothing is printed)
scripts/make-env.sh

# 3. Build the four JARs (the Docker images copy them)
scripts/build-jars.sh

# 4. Start MySQL and the four applications; wait until all five say "healthy"
docker compose up --build -d
docker compose ps
```

5. Open **http://localhost:8081**. Register (choose a region), sign in, open a game, choose a
   plan, tick the acknowledgement, press **Pay** on the simulated payment page (no card is
   charged), then **Play**.

The administrator account is `admin@gameflix.test`; its password is `ADMIN_PASSWORD` in your
`.env`. Stop with `docker compose down` (keeps the data). Start again from empty, seeded tables
with `scripts/demo-reset.sh` (it **deletes** this project's database volume).

The first run downloads Maven libraries and Docker base images, which is most of the time.

**Demo tool, not a product feature:** `scripts/demo-time-travel.sh <username> renew-due` moves a
user's subscription period end to one minute ago, and `... grace-over` moves a grace period's start
to 8 days ago, so renewal, the 7-day grace period and the end of access can be shown without
waiting (the lifecycle job applies them within `GAMEFLIX_JOBS_INTERVAL_SECONDS`). It changes only
this project's Compose MySQL and refuses to run against any other container.

## Environment variables (`.env`)

`scripts/make-env.sh` writes all of them; `.env.example` shows the format.

| Variable | Used by | Meaning |
|---|---|---|
| `MYSQL_ROOT_PASSWORD` | mysql | Root password inside the MySQL container (health check and first-start script only) |
| `AUTH_DB_PASSWORD`, `CATALOG_DB_PASSWORD`, `SUBSCRIPTION_DB_PASSWORD` | mysql, each service | Password of each service's own MySQL account |
| `JWT_SECRET` | auth, catalog, subscription | Base64, at least 32 bytes. Auth signs tokens with it; the others check them. Services refuse to start without it. |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | auth | The administrator created at first start |
| `MYSQL_HOST_PORT`, `AUTH_HOST_PORT`, `WEB_HOST_PORT`, `CATALOG_HOST_PORT`, `SUBSCRIPTION_HOST_PORT` | compose | Ports on your Mac (defaults 3307, 8080, 8081, 8082, 8083) |
| `SESSION_STALE_SECONDS` (optional) | subscription | Seconds before an un-ended play session stops counting (default 180) |

Since release 2 work began (run 02-flyway, ADR-005), each service's tables are created by Flyway
migrations in `<module>/src/main/resources/db/migration`; Hibernate only validates them.

Compose also sets, per container: `SPRING_DATASOURCE_URL`, `MYSQL_USER`, `MYSQL_PASSWORD`,
`CATALOG_BASE_URL`, `AUTH_BASE_URL`, `SUBSCRIPTION_BASE_URL`. Each module's README lists what it
reads when run outside Docker.

## Tests

| Module | Command | Needs | Tests |
|---|---|---|---|
| auth-service | `scripts/with-env.sh auth ./mvnw test` | MySQL from Compose (`docker compose up -d mysql`) | 16 integration + 7 Mockito |
| catalog-service | `cd catalog-service && ./mvnw test` | nothing | 10 Mockito + 1 security |
| subscription-service | `cd subscription-service && ./mvnw test` | nothing | 12 Mockito + 1 security |
| web-frontend | `cd web-frontend && ./mvnw test` | nothing | 4 Mockito + 3 plain unit |

Results and what each test proves: `docs/TEST_REPORT.md`. GitHub Actions
(`.github/workflows/ci.yml`) runs all four on every push to `main`, builds the images, uploads a
CycloneDX SBOM per image (Syft) and fails on any CRITICAL Trivy finding.

## Known limitations

GameFlix is a course build, not a production service. The main limits:
- **No real payment.** Checkout ends on a simulated payment page (Pay / Decline).
- **No HTTPS**, so the sign-in cookie has no `Secure` flag; run it on your own machine only.
- **No email** (no verification, no password reset, no payment-failure notices).
- **Payment and renewal are simulated**; the demo moves dates with `scripts/demo-time-travel.sh`.
- **Play sessions** stay counted while the playing page sends its heartbeat (every 60 seconds)
  and stop counting 180 seconds after the last one.
- Release 2 is being built run by run (`work/backlog.md`); `docs/STATUS.md` says which parts exist.

The full list, with SRS numbers and how each would be added: `docs/KNOWN_LIMITATIONS.md`.
Shortcuts taken on purpose: `docs/TECH_DEBT.md`.

## Documents

| File | What is in it |
|---|---|
| `docs/SPEC.md` | The build specification |
| `docs/adr/` | Architecture decision records |
| `docs/walkthroughs/` | Each feature traced request by request through the code |
| `docs/TEST_REPORT.md` | Test results and what they prove |
| `docs/VERIFICATION.md` | Each generated component, its test, one change to consider |
| `docs/KNOWN_LIMITATIONS.md`, `docs/TECH_DEBT.md` | Deferred features; shortcuts |
| `docs/evidence/` | Test output, curl transcripts, SBOMs, Trivy output per phase |
| `docs/STATUS.md` | Where the build stands; what Debra still has to check |
| `DECISION_LOG.md`, `PROMPT_JOURNAL.md`, `CHANGELOG.md` | Decisions, AI prompts, user-visible changes |

## AI disclosure

Most of the code and documents in this repository were generated by AI (Anthropic's Claude Code,
working from `docs/SPEC.md` and `CLAUDE.md`), reviewed by Debra Salorino. Details, and what was
checked how: `docs/AI_DISCLOSURE.md`. AI-generated commits start with `[AI-assisted]`; Debra's own
commits start with `Human-written:`.
