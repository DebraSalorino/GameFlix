# Changelog

One line per user-visible change, newest first within each date.

## 2.1.0 (2026-12-08: UX backlog, runs 30 to 37)
- Administrator pages: `/admin` as link panels, dense tables that scroll on a phone, the game's cover and a "Danger zone" for Archive and Delist; the audit log groups the rows of one request under a heading and shows the details in a `<details>` element. The recover, delete, export and error pages sit in one centred panel, like sign-in and register (run 30). No template has an inline style or a colour outside the design values (run 37).

- Plans, checkout, account, profiles, favorites, history and the playing page use panels, cover cards and order summaries; no inline styles on these pages (run 36).
- The game page has a breadcrumb, the cover beside the details, a "Your access" checklist of the five conditions, a leaving-soon notice and "More like this" (run 35).
- `GET /api/v1/access-check` explains, without playing, each of the five access conditions for a game; regions have readable names (run 34, D-124).
- The catalog page has a featured game, genre chips, rows (Jump back in, New on GameFlix, Last chance to play, Popular) and cover cards; a grid of 24 games a page (run 33).
- Games show cover art: ten imported ChatGPT covers (`scripts/import-covers.sh`) and a drawn cover for every other game (run 32).
- The catalog has 100 games in 11 genres, read from a data file; run `scripts/demo-reset.sh` once to see them (run 31).
- Every page has the dark GameFlix look: a new top bar with search and an account menu, self-hosted Bootstrap and fonts, no requests to a CDN (run 30).

## 2.0.1 (2026-12-07)

Run 29, Debra's follow-ups (D-111 to D-113).

- Search finds a game when each word matches on its own, one by a typo and another by a word start ("embr was" finds Ember Wastes Run).
- New `user_id` indexes: starting a game no longer slows down as play sessions accumulate, and its p99 under load now meets the SRS target; results in `docs/PERFORMANCE.md`.
- `GAMEFLIX_JOBS_ENABLED=false` in `.env` now switches the scheduled jobs off in the Compose stack.

## 2.0.0 (2026-12-07)

Release 2 (`docs/SPEC-R2.md`), built as backlog runs 01 to 28 (`work/done/`).

- The documents describe release 2: README, runbook, known limitations, technical debt, test report, walkthrough index, this changelog (run 28).
- `java tools/LoadCheck.java` measures the running stack against the SRS performance thresholds; results in `docs/PERFORMANCE.md` (run 27).
- CI scans the home, sign-in, registration, plans and game pages with axe and fails on critical or serious accessibility faults; screen readers no longer get a reference to a missing error message on the sign-in fields (run 26).
- Each service's API is described in an OpenAPI 3.1 file in `docs/api/`; the build fails when the code and the file list different paths or methods (run 25).
- Users can delete their account, restore it within 14 days with a recovery code, and it is anonymized afterwards (run 24).
- Users download all their data as one JSON file through a link that works once (run 23).
- Administrators see the three services' audit logs on one page, with a service filter (run 22).
- Administrators look up accounts, change a region, unlock, cancel a subscription and grant game overrides (run 21).
- Administrators manage the catalog: create, edit, publish, archive and delist games, and schedule tier changes (run 20).
- Play keeps working through a short Catalog outage (access rules cached for 60 seconds); support overrides can let one user play one game (run 19).
- Play sessions belong to a profile and device; the playing page keeps the session alive with a heartbeat and stops when access ends; plays appear in History (run 18).
- Upgrade a plan at once for a prorated (simulated) charge, or switch to a lower plan at renewal (run 17).
- Plans renew at the end of the period; a failed (simulated) payment gives 7 days of grace with a banner, then access ends until the user pays on "Update payment"; demo time-travel script (run 16).
- Cancel a plan at the end of its period (with a confirmation step); the account page shows the plan status and a billing history (run 15).
- Play history per profile with a History page; "Popular on GameFlix" when a search finds nothing; deleting a profile also deletes its favorites and history (run 14).
- Favorites per profile: buttons on the catalog and game pages, and a Favorites page (run 13).
- Catalog search tolerates typos and matches word starts, best matches first (run 12).
- A game's tier can change on a scheduled date; the game page shows "Moves to {plan} on {date}" (run 11).
- "Who's playing?" picker after sign-in, profile management page, and the selected profile in the navigation (run 10).
- Accounts have up to five profiles (API): create, rename, delete, select; the token carries the selected profile (run 09).
- Sign-in and registration are rate limited (15 per email and 30 per address in 15 minutes; 3 registrations per address per hour) with a "Too many attempts" page (run 08).
- The account page can change the password (which signs out every device) and turn GameFlix news and offers on or off; registration has an unticked "Send me GameFlix news and offers" box (run 07).
- Users stay signed in for up to 7 days: a refresh token renews the 15-minute sign-in automatically, and reusing a stolen refresh token signs that sign-in out everywhere (run 06).
- Ten wrong passwords within 15 minutes lock an account for 30 minutes; the sign-in page shows the same generic message (run 05).
- Tokens name their signing key (`kid`), so the secret can be rotated without signing users out of the catalog and subscription services (`docs/RUNBOOK.md`); services can call each other with a short-lived service token (run 04).
- Every request carries a correlation id, and each service keeps an append-only audit log that administrators can read at `/api/v1/admin/audit` (run 03).
- Tables are now created by Flyway migrations and checked by Hibernate at startup; a release 1 database is accepted as-is (run 02, ADR-005).
- The release 1 demo is tagged `v1.0-demo`; `scripts/flow-check.sh` re-runs the end-to-end page checks (46) and `scripts/verify.sh` runs it (run 01).

## 1.0.0 (2026-12-02, tag `v1.0-demo`)
- A game that is not published (draft or archived) can no longer be played, even by someone who knows its id; it answers "Game not found" (D-63).
- The catalog's tier filter now shows every game available at that tier, for example "Available at tier 2" shows tier 1 and tier 2 games (D-64).
- README with clone-to-running steps, environment variables and known limitations; `scripts/make-env.sh` creates `.env`; four ADRs, a test report and an AI disclosure.
- The whole stack starts with Docker Compose (MySQL plus four health-checked containers); `scripts/demo-reset.sh` gives a fresh demo database.
- CI on every push: tests, Docker images, CycloneDX SBOMs and a Trivy gate that fails on CRITICAL findings. Embedded Tomcat raised to 11.0.29 to clear four CRITICAL CVEs.
- Web frontend: catalog with search, filters and paging; game pages that change with who is looking; register and sign in; plans, checkout with the withdrawal acknowledgement, simulated payment; play with denial messages; account page with active sessions; graceful 401 redirect and error page.
- Subscription service: plans priced in the account's currency, simulated checkout with the withdrawal acknowledgement, Pay/Decline confirmation, current subscription (M-04).
- Play requests run the five-condition access decision with reason codes; play sessions can be listed and ended (M-05, M-06).
- Catalog service: browse, search and filter visible games; game details; genres; access rules for signed-in callers; 12 sample games (M-03, M-07).
- Legacy `POST /register` and `POST /login` with the exact course response bodies (M-02).
- Accounts have a region (US, EU or UK; default US), shown by `/api/users/me` and carried in the login token (M-01).
- An administrator account is created at first start from `ADMIN_EMAIL` and `ADMIN_PASSWORD` (M-07).
- Auth service exposes a public `/actuator/health`.
- Repository skeleton: `auth-service/` copied from `gameflix-auth-service` (17 tests passing), Compose MySQL with one schema and one account per service, `.env.example`.
