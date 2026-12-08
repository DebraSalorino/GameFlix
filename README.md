# GameFlix

GameFlix is the access-control layer of a game subscription service: it decides **who may play
which game**. It does not stream games. HCDD 412 (Penn State) final project by Debra Salorino.

Four Spring Boot 4.1.1 applications (Java 21) and one MySQL 8.0 database, run together with
Docker Compose. This is release 2 (`docs/SPEC-R2.md`); release 1 is the tag `v1.0-demo`.

| Component | Port | What it does |
|---|---|---|
| `web-frontend` | 8081 | Thymeleaf web pages; the only part a person uses. Sign-in cookies with refresh, rate limits, profile picker, account and privacy pages, administrator pages under `/admin` |
| `auth-service` | 8080 | Accounts, passwords, signed JWTs (`role`, `region`, `profileId`, key id `kid`); lockout, refresh tokens, password change, marketing consent, up to five profiles, data export, account deletion and recovery, administrator account tools; legacy `/register` and `/login` |
| `catalog-service` | 8082 | Games, genres, typo-tolerant search; tier schedules and access rules; favorites and play history per profile; popular titles; administrator game management |
| `subscription-service` | 8083 | Plans, simulated checkout, the lifecycle (renewal, grace, past due, cancel, expiry), invoices, plan changes; the play access decision with reason codes, sessions with heartbeat, entitlement overrides |
| `mysql` | 3307 on your Mac | One schema and one database account per service |

Each of the three services keeps an append-only audit log (append-only in code, TD-11), which administrators read at
`/admin/audit`.

```
Browser ──► web-frontend ──► auth-service ─────────► MySQL (auth)
                        │          ├──► catalog-service (profile library, export, deletion)
                        │          └──► subscription-service (export, sessions, deletion)
                        ├──► catalog-service ───────► MySQL (catalog)
                        └──► subscription-service ──► MySQL (subscription)
                                     └──► catalog-service (access rules, play history)
```
Catalog and Subscription check each token themselves with the shared signing key, picked by the
token's `kid` (`docs/adr/ADR-001-self-verified-tokens.md`); they never call Auth. Auth calls the
other two with the user's token, or, in the account-deletion job where no user is signed in, with
a 60-second SERVICE token (`docs/adr/ADR-008-service-tokens.md`).

### What release 2 added
- Tables created by Flyway migrations (ADR-005); correlation ids and an audit log in every service.
- Account security: lockout after ten wrong passwords, rotating refresh tokens (ADR-006),
  password change, marketing consent, sign-in and registration rate limits.
- Profiles: up to five per account, a "Who's playing?" picker, favorites and play history per
  profile.
- Catalog: tier schedules ("Moves to {plan} on {date}"), typo-tolerant search, "Popular on
  GameFlix".
- Subscriptions: statuses, invoices, cancellation, renewal with a 7-day grace period, recovery,
  prorated upgrades and downgrades at renewal (ADR-007).
- Play: sessions per profile and device, a heartbeat every 60 seconds, a 60-second access-rules
  cache, administrator overrides.
- Administration: games and tier schedules, account lookup (region, unlock, cancel, overrides),
  the audit viewer.
- Privacy: a one-time data export and account deletion with a 14-day recovery code.
- Engineering: OpenAPI files with a contract test, an accessibility gate in CI, a load check.

## How it looks

Release 2.1 (runs 30 to 37) gives every page one dark design, written down in
`docs/design/DESIGN.md` (colours, type, spacing, components and page layouts) with two mockups in
`docs/design/reference/`. The styles are in `web-frontend/src/main/resources/static/css/gameflix.css`,
one section per component; no page has an inline style.

- **Covers:** put the original images in `cover-originals/` (git-ignored; one file per game, named
  by its slug) and run `scripts/import-covers.sh`; it crops them to 3:4, resizes them to 600 by
  800 and writes `web-frontend/src/main/resources/static/covers/`. A game without a file shows a
  drawn cover (`/covers/generated/<slug>.svg`). Rebuild the web frontend afterwards.
- **The 100 games:** the catalog is read from `catalog-service/src/main/resources/seed/games.json`
  when the database is empty, so an existing database keeps its old games: run
  `scripts/demo-reset.sh` once to see all 100.
- **Screenshots:** `scripts/screenshots.sh <name>` saves the five public pages under
  `docs/evidence/screens/<name>/`.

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

# 4. Start MySQL and the four applications; --wait returns once all five are healthy
docker compose up --build -d --wait
docker compose ps
```

5. Open **http://localhost:8081**. Register (choose a region), sign in, open a game, choose a
   plan, tick the acknowledgement, press **Pay** on the simulated payment page (no card is
   charged), then **Play**.

The first run downloads Maven libraries and Docker base images, which is most of the time.
Stop with `docker compose down` (keeps the data). Day-to-day operation (logs, health, rolling
back, rotating the signing key, the jobs switch): `docs/RUNBOOK.md`.

### The administrator
Sign in at http://localhost:8081/login as `admin@gameflix.test` (`ADMIN_EMAIL`) with the password
`ADMIN_PASSWORD` from your `.env` (look it up in the file; do not paste it anywhere). The
navigation then shows **Admin**, which opens `/admin`: `/admin/games` (games and tier schedules),
`/admin/accounts` (search, region, unlock, cancel, overrides) and `/admin/audit` (the three
audit logs). A visitor who is not signed in is sent to the sign-in page; any other signed-in
user gets the 404 page.

## Scripts and demo tools

| Command | What it does |
|---|---|
| `scripts/verify.sh quick` | Tests of all four modules (`./mvnw verify`, which includes the API contract test) |
| `scripts/verify.sh` | The single definition of done: the tests, then build the JARs, start the stack and run `scripts/flow-check.sh` |
| `scripts/flow-check.sh` | Drives the running site with curl like a browser (register, sign in, subscribe, play, profiles, administration, export, deletion and more); one PASS or FAIL line per check, exit 1 on any FAIL |
| `scripts/demo-reset.sh` | Fresh demo data: **deletes** this project's database volume, rebuilds and starts the stack, so the seeders run again. Needed once after run 31 to get the 100 games (a database seeded earlier keeps its 12) |
| `scripts/demo-time-travel.sh <username> renew-due` | Moves the period end of the user's ACTIVE or CANCELED subscription to one minute ago |
| `scripts/demo-time-travel.sh <username> grace-over` | Moves the grace start of the user's GRACE subscription to 8 days ago |
| `scripts/demo-time-travel.sh <username> deletion-due` | Moves the deletion request of a PENDING_DELETION account to 15 days ago |
| `scripts/a11y-gate.sh a11y-results/*.json` | Reads axe scan results and fails on any critical or serious violation (the CI `accessibility` job runs it) |
| `java tools/LoadCheck.java` | Load check against the running stack, one PASS or MISS line per SRS threshold (`docs/PERFORMANCE.md`) |
| `scripts/with-env.sh <auth\|catalog\|subscription\|web> <command>` | Runs a command in a module folder with `.env` loaded (tests or a service outside Docker) |

**`demo-time-travel.sh` is a demo tool, not a product feature.** Renewal, the 7-day grace
period and anonymization 14 days after a deletion request would take days to show, so the script
changes one user's date and the job does the rest on its next run: the subscription lifecycle job
every `GAMEFLIX_JOBS_INTERVAL_SECONDS` (5 seconds locally), the account-deletion job every 60
seconds. It changes only this project's Compose MySQL and refuses to run against any other
container.

### Fallback to release 1
If release 2 ever breaks the demo, go back to the graded release 1 state (`v1.0-demo`):
```bash
git checkout v1.0-demo
scripts/demo-reset.sh
```
`git checkout` needs a clean working tree. `scripts/demo-reset.sh` deletes every local account,
subscription and session. Come back with `git checkout main` and `scripts/demo-reset.sh` again.
Details: `docs/RUNBOOK.md`.

## Environment variables (`.env`)

`scripts/make-env.sh` writes all of them (random secrets, nothing printed); on an existing `.env`
it only appends missing non-secret settings. `.env.example` shows the format and the defaults.

| Variable | Used by | Meaning | `make-env.sh` writes |
|---|---|---|---|
| `MYSQL_ROOT_PASSWORD` | mysql | Root password inside the MySQL container (health check, first-start script, demo time travel) | random |
| `AUTH_DB_PASSWORD`, `CATALOG_DB_PASSWORD`, `SUBSCRIPTION_DB_PASSWORD` | mysql, each service | Password of each service's own MySQL account | random |
| `JWT_SECRET` | auth, catalog, subscription | Base64, at least 32 bytes. Auth signs tokens with it; the others check them. Services refuse to start without it. | random |
| `JWT_KEY_ID` | auth, catalog, subscription | The signing key's id, written as `kid` in every token header | `k1` |
| `JWT_PREVIOUS_SECRET`, `JWT_PREVIOUS_KEY_ID` | catalog, subscription | Only during a key rotation (`docs/RUNBOOK.md`): the previous key and its id; empty otherwise | empty |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | auth | The administrator created at first start | `admin@gameflix.test`, random |
| `RATE_LIMIT_LOGIN_PER_ACCOUNT`, `RATE_LIMIT_LOGIN_PER_IP` | web | Sign-ins allowed per email and per browser address in 15 minutes (SRS values 15 and 30) | 100 each (the flow check signs in often, D-87) |
| `RATE_LIMIT_REGISTER_PER_IP` | web | Registrations allowed per browser address per hour (SRS value 3) | 100 (D-87) |
| `GAMEFLIX_JOBS_INTERVAL_SECONDS` | subscription | How often the lifecycle job runs (renewals, grace, expiry, stale sessions); default 60 | 5 (D-95) |
| `GAMEFLIX_JOBS_ENABLED` | auth, subscription | The jobs switch: `false` stops Auth's account-deletion job and Subscription's lifecycle job (D-112) | not written; Compose uses `true` (in `.env` it would also reach the tests) |
| `SESSION_STALE_SECONDS` (optional) | subscription | Seconds after the last heartbeat before a play session stops counting (default 180) | not written; Compose uses 180 |
| `MYSQL_HOST_PORT`, `AUTH_HOST_PORT`, `WEB_HOST_PORT`, `CATALOG_HOST_PORT`, `SUBSCRIPTION_HOST_PORT` | compose | Ports on your Mac | 3307, 8080, 8081, 8082, 8083 |

Each service's tables are created by Flyway migrations in
`<module>/src/main/resources/db/migration`; Hibernate only validates them (ADR-005).

Compose also sets, per container: `SPRING_DATASOURCE_URL`, `MYSQL_USER`, `MYSQL_PASSWORD`,
`CATALOG_BASE_URL`, `AUTH_BASE_URL`, `SUBSCRIPTION_BASE_URL`. Each module's README lists what it
reads when run outside Docker.

## Tests

| Module | Command | Needs | Tests |
|---|---|---|---|
| auth-service | `scripts/with-env.sh auth ./mvnw test` | MySQL from Compose (`docker compose up -d mysql`) | 223 |
| catalog-service | `cd catalog-service && ./mvnw test` | nothing | 237 |
| subscription-service | `cd subscription-service && ./mvnw test` | nothing | 240 |
| web-frontend | `cd web-frontend && ./mvnw test` | nothing | 268 |

`scripts/verify.sh quick` runs all four; `scripts/verify.sh` adds the whole stack and
`scripts/flow-check.sh`. Counts are from the final `scripts/verify.sh` of run 28. Results and what
each test proves: `docs/TEST_REPORT.md`. GitHub Actions (`.github/workflows/ci.yml`) runs on
every push and pull request to `main`: the tests of all four modules, the images, a CycloneDX SBOM
per image (Syft), a Trivy scan that fails on any CRITICAL finding, and the `accessibility` job
(axe on five public pages, then `scripts/a11y-gate.sh`).

## Known limitations

GameFlix is a course build, not a production service. The main limits:
- **No real payment.** Checkout, renewals and upgrades end on a simulated payment page
  (Pay / Decline); the account page has a "Simulation only" switch for a failing card.
- **No HTTPS**, so the sign-in cookies have no `Secure` flag; run it on your own machine only.
- **No email** (no verification, no password reset, no lock, payment or deletion notices). The
  export link and the recovery code are shown on the page instead.
- **Renewal is simulated**; the demo moves dates with `scripts/demo-time-travel.sh`.
- **Play sessions** stay counted while the playing page sends its heartbeat (every 60 seconds)
  and stop counting 180 seconds after the last one.
- **One instance of each service:** the rate limits and the access-rules cache are kept in
  memory, so a restart resets them.
- **Administrator forms** rely on SameSite=Strict cookies, not CSRF tokens.
- **The entitlement check misses its p95 and p99 thresholds** in the load check
  (`docs/PERFORMANCE.md`, TD-28); the other thresholds pass.

The full list, with SRS numbers and how each would be added: `docs/KNOWN_LIMITATIONS.md`.
Shortcuts taken on purpose: `docs/TECH_DEBT.md`.

## Documents

| File | What is in it |
|---|---|
| `docs/SPEC-R2.md` | The release 2 specification (wins over SPEC.md where they disagree) |
| `docs/SPEC.md` | The release 1 build specification |
| `docs/api/` | OpenAPI 3.1 files for the three services; `ApiContractTest` keeps them in step with the code |
| `docs/adr/` | Architecture decision records (ADR-001 to ADR-008) |
| `docs/walkthroughs/` | Each feature traced request by request through the code; `docs/walkthroughs/README.md` maps each run to its walkthrough |
| `docs/RUNBOOK.md` | Start, stop, logs, health, fresh data, roll back to a tag, rotate the signing key, jobs switch |
| `docs/PERFORMANCE.md` | Load check results against the SRS thresholds |
| `docs/TEST_REPORT.md` | Test results and what they prove |
| `docs/VERIFICATION.md` | Each generated component, its test, one change to consider |
| `docs/KNOWN_LIMITATIONS.md`, `docs/TECH_DEBT.md` | Deferred features; shortcuts |
| `docs/evidence/` | Test output, curl transcripts, SBOMs, Trivy and axe output per phase and run |
| `docs/STATUS.md` | Where the build stands; what Debra still has to check |
| `work/` | The release 2 unattended build: run protocol, backlog, one folder per run |
| `DECISION_LOG.md`, `PROMPT_JOURNAL.md`, `CHANGELOG.md` | Decisions, AI prompts, user-visible changes |

## AI disclosure

Most of the code and documents in this repository were generated by AI (Anthropic's Claude Code,
working from `docs/SPEC.md`, `docs/SPEC-R2.md` and `CLAUDE.md`; release 2 was built in unattended
runs listed in `work/backlog.md`), reviewed by Debra Salorino. Details, and what was checked how:
`docs/AI_DISCLOSURE.md`. AI-generated commits start with `[AI-assisted]`; Debra's own commits
start with `Human-written:`.
