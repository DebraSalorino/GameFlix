# Build status

A new session starts here. Written by Claude Code at the end of the unattended run (D-25).

**Phase in progress:** none. Phases 0 to 6 are done. Phase 7 (the demo) is Debra's.
**Last updated:** 2026-12-03, after prompt P-04 (decision statuses accepted); P-03 (SPEC.md wording); P-02 (D-63 access rules only for PUBLISHED games, D-64
"available at tier" filter, SRS numbers, decision statuses)
**Code state:** feature freeze since phase 5, plus the two changes Debra asked for in P-02.
54 of 54 automated tests pass. The local stack (`gameflix-final`) is running and healthy at
http://localhost:8081 with the P-02 changes built in.

## Fallback (the graded release 1 demo)
If release 2 work ever breaks the demo, go back to the tagged release 1 state:
```bash
git checkout v1.0-demo
scripts/demo-reset.sh
```
`v1.0-demo` is commit `8556170` (tagged by run 01-safety-net, D-66). Never move this tag.
- `git checkout` needs a clean working tree (commit or stash first) and leaves a detached HEAD.
- **`scripts/demo-reset.sh` runs `docker compose down -v`: it deletes every local account,
  subscription and session** in this project's database, then reseeds.
- Return afterwards with `git checkout main` (and `scripts/demo-reset.sh` again, because a
  release 2 database may not suit release 1 code).

## Release 2 backlog (work/backlog.md)
| Run | Result | Evidence |
|---|---|---|
| 01-safety-net | done: tag `v1.0-demo` on `8556170`; `scripts/flow-check.sh` (46 checks) run by `scripts/verify.sh`; Fallback section above | `work/done/01-safety-net/result.md`, `docs/evidence/run-01-safety-net.txt` |
| 02-flyway | done: Flyway V1 in all three services, Hibernate validates; release 1 volumes baseline unchanged (proved with the `v1.0-demo` build); TD-01 repaid; ADR-005 | `work/done/02-flyway/result.md`, `docs/evidence/run-02-flyway.txt` |
| 03-audit-and-correlation | done: append-only `audit_log` (V2) and `GET /api/v1/admin/audit` in all three services; correlation id filter; frontend sends `X-Correlation-Id`/`X-Forwarded-For`; review blocker (commas-only header) fixed | `work/done/03-audit-and-correlation/result.md`, `docs/evidence/run-03-audit-and-correlation.txt` |
| 04-key-ids-and-service-token | done: `kid` header and two-key `KeyIdJwtDecoder` (rotation in `docs/RUNBOOK.md`); 60-second SERVICE token, accepted only on `/api/v1/internal/**`; `CurrentUser.profileId`; jobs switch | `work/done/04-key-ids-and-service-token/result.md`, `docs/evidence/run-04-key-ids-and-service-token.txt` |
| 05-lockout | done: 10 wrong passwords in 15 minutes lock an account for 30 minutes (generic 401 on both logins, one bcrypt check always); ACCOUNT_LOCKED audit row; optimistic locking stops parallel logins from losing counts | `work/done/05-lockout/result.md`, `docs/evidence/run-05-lockout.txt` |
| 06-refresh-tokens | done: 7-day rotating refresh tokens (hash stored, reuse revokes the family), `/api/v1/auth/refresh` and `/logout`; frontend `gf_token` (840 s) + `gf_refresh` with a refresh interceptor | `work/done/06-refresh-tokens/result.md`, `docs/evidence/run-06-refresh-tokens.txt` |
| 07-password-and-consent | done: password change (signs out every device), marketing consent at registration and on the account page, audited | `work/done/07-password-and-consent/result.md`, `docs/evidence/run-07-password-and-consent.txt` |
| 08-rate-limiting | done: sign-in (15 per email, 30 per address per 15 min) and registration (3 per address per hour) limits with a 429 page; local .env raises them (D-87) | `work/done/08-rate-limiting/result.md`, `docs/evidence/run-08-rate-limiting.txt` |
| 09-profiles-api | done: up to five profiles per account (API), select into the token, profileId at login with one profile | `work/done/09-profiles-api/result.md`, `docs/evidence/run-09-profiles-api.txt` |
| 10-profiles-pages | done: "Who's playing?" picker, profile management with delete confirmation, profile in the navigation | `work/done/10-profiles-pages/result.md`, `docs/evidence/run-10-profiles-pages.txt` |
| 11-tier-schedule | done: tiers from a schedule (v1.0-demo tiers kept), "Moves to {plan} on {date}" on the game page | `work/done/11-tier-schedule/result.md`, `docs/evidence/run-11-tier-schedule.txt` |
| 12-search | done: typo-tolerant prefix search, best match first | `work/done/12-search/result.md`, `docs/evidence/run-12-search.txt` |
| 13-favorites | done: per-profile favorites (API, buttons, Favorites page) | `work/done/13-favorites/result.md`, `docs/evidence/run-13-favorites.txt` |
| 14-play-history | done: play history and History page, "Popular on GameFlix", profile delete also deletes its library in Catalog | `work/done/14-play-history/result.md`, `docs/evidence/run-14-play-history.txt` |
| 15-subscription-states | done: lifecycle statuses, invoices, cancel at period end, billing history | `work/done/15-subscription-states/result.md`, `docs/evidence/run-15-subscription-states.txt` |
| 16-renewal-and-grace | done: lifecycle job (renewal, grace, past due, expiry), recovery, grace banner, demo time travel | `work/done/16-renewal-and-grace/result.md`, `docs/evidence/run-16-renewal-and-grace.txt` |
| 17-plan-changes | done: prorated upgrades now, downgrades at renewal, plans and upgrade pages | `work/done/17-plan-changes/result.md`, `docs/evidence/run-17-plan-changes.txt` |
| 18-sessions-and-heartbeat | done: sessions per profile and device, heartbeat re-checking access, stale sessions closed, plays recorded in History | `work/done/18-sessions-and-heartbeat/result.md`, `docs/evidence/run-18-sessions-and-heartbeat.txt` |
| 19-cache-and-overrides | done: 60-second access-rules cache (play survives a short Catalog outage), entitlement overrides | `work/done/19-cache-and-overrides/result.md`, `docs/evidence/run-19-cache-and-overrides.txt` |
| 20-admin-catalog | done: administrator catalog and tier-schedule pages, audited; flow-check cache step pauses Catalog (D-101) | `work/done/20-admin-catalog/result.md`, `docs/evidence/run-20-admin-catalog.txt` |
| 21-admin-accounts | done: administrator account search, region, unlock, cancel, overrides; audited | `work/done/21-admin-accounts/result.md`, `docs/evidence/run-21-admin-accounts.txt` |
| 22-audit-viewer | done: administrator audit page merging the three services' logs | `work/done/22-audit-viewer/result.md`, `docs/evidence/run-22-audit-viewer.txt` |
| 23-data-export | done: one-time JSON export of an account's data from the three services | `work/done/23-data-export/result.md`, `docs/evidence/run-23-data-export.txt` |
| 24-account-deletion | done: deletion with a recovery code, sign-in refusal, anonymization after 14 days | `work/done/24-account-deletion/result.md`, `docs/evidence/run-24-account-deletion.txt` |
| 25-api-contract | done: OpenAPI 3.1 files in `docs/api/` and `ApiContractTest` in each service, failing the build on path/method drift | `work/done/25-api-contract/result.md`, `docs/evidence/run-25-api-contract.txt` |
| 26-accessibility-gate | done: `scripts/a11y-gate.sh` and the CI `accessibility` job (axe on five public pages); local scan: no violations; sign-in error element fixed | `work/done/26-accessibility-gate/result.md`, `docs/evidence/run-26-accessibility-gate.txt` |
| 27-performance-check | done: `tools/LoadCheck.java`; search, API and page thresholds pass, the entitlement check misses p95 and p99 (likely a missing `user_id` index, TD-28) | `work/done/27-performance-check/result.md`, `docs/PERFORMANCE.md`, `docs/evidence/load-check.txt` |

## Done (release 1)
| Phase | Result | Evidence |
|---|---|---|
| 0 Setup | `auth-service/` copied (without `.git`, `.env`, `application-local.properties`, `target/`); 17 of 17 tests pass against the Compose MySQL on port 3307. | `docs/evidence/phase-0.txt` |
| 1 Auth | Region on account and token, nullable email, admin seed, legacy `/register` and `/login`. 23 of 23 tests pass (16 integration, 7 Mockito). The four legacy bodies match byte for byte with curl; the decoded token shows `region`. | `docs/evidence/phase-1.txt` |
| 2 Catalog | Games, genres, search/filter/paging, detail, access rules, 12 seeded games. 8 of 8 tests pass with no MySQL. `GET /api/v1/games?q=` returns the 10 visible seeded games. | `docs/evidence/phase-2.txt` |
| 3 Subscription | Plans, checkout, payment confirmation, current subscription, the five-condition access decision, sessions. 13 of 13 tests pass with no MySQL. All five reason codes, a 201 grant and a 503 with Catalog stopped produced with curl. | `docs/evidence/phase-3.txt` |
| 4 Frontend | Every page in SPEC section 8. 7 of 7 tests pass. Register, sign in, browse, subscribe, play, sessions, the 401 redirect and the 503 error page driven with curl: 34 of 34 checks pass. One bug found and fixed (a model attribute named `session`). | `docs/evidence/phase-4.txt` |
| 5 Stack and pipeline | Compose runs MySQL and the four apps, all health-checked and running as user 10001. CI workflow pushed. Trivy first failed on 4 CRITICAL Tomcat CVEs; fixed with Tomcat 11.0.29 (D-54); all four images now pass. SBOMs made. | `docs/evidence/phase-5.txt`, `docs/evidence/trivy-*.txt`, `docs/evidence/sbom/` |
| 6 Documents | README, ADRs 001 to 004, test report, AI disclosure, known limitations, technical debt, verification notes, module READMEs. A fresh clone followed the README alone and reached five healthy containers in 30 seconds, then passed all 34 flow checks. | `docs/evidence/phase-6.txt` |
| P-02 changes | Access rules (and so play) refused for non-PUBLISHED games: DRAFT game 8 now 404 with no session; LICENSE_EXPIRED still works. Tier filter shows tier ≤ N (tier=1/2/3 → 4/7/10 games), labelled "Available at tier N". 3 new tests; phase 3 curl check re-run: all five codes, 201, 503 with Catalog stopped. Frontend flow 34/34. | `docs/evidence/prompt-02.txt` |

Every phase has walkthroughs in `docs/walkthroughs/` (eight files) and decisions in
`DECISION_LOG.md` (D-27 to D-64). On 2026-12-03 Debra accepted every entry that was "Pending
review": 41 as a batch and six (D-05, D-20, D-36, D-40, D-49, D-58) reviewed individually. No
decision is pending now except D-24's eight rules, which stay "accepted in principle". ADR-001
to ADR-004 are all Accepted.

## Failed or not done
- **GitHub Actions results not verified.** `gh` is not installed and the repository is private,
  so Claude Code could not read the runs. The workflow's YAML parses and every input it uses
  exists in the pinned action versions, but nobody has seen a green run yet. Per CLAUDE.md a red
  run must be fixed before the demo.
- **No real browser was used.** All page checks were done with curl reading the HTML.
- **"Under 10 minutes" was measured with warm caches only** (30 s). A first-ever run also downloads
  Maven libraries and Docker images (D-58).
- Nothing failed three times; no phase was skipped.

## How to run things locally
- Whole stack from scratch: `scripts/make-env.sh` (only if there is no `.env`), `scripts/build-jars.sh`,
  `docker compose up --build -d`, then http://localhost:8081
- Fresh demo data (deletes this project's database volume): `scripts/demo-reset.sh`
- Stop / start without losing data: `docker compose down` / `docker compose up -d`
- Tests: `scripts/with-env.sh auth ./mvnw test` (needs `docker compose up -d mysql`);
  `cd catalog-service && ./mvnw test` (and the same in `subscription-service`, `web-frontend`;
  they need nothing)
- Run one service outside Docker: `scripts/with-env.sh catalog ./mvnw spring-boot:run`
- The administrator: `admin@gameflix.test`, password = `ADMIN_PASSWORD` in `.env`

## For Debra to check
- Run 26: check the `accessibility` job on GitHub Actions (Claude Code cannot read CI results): it should be green and list an `accessibility-results` artifact; a local scan of the five public pages found no violations (`docs/evidence/a11y/`).
- Run 18: keep a playing page open in a browser for a few minutes (the heartbeat keeps the session on the account page); with a screen reader, the heartbeat status is announced.
- Run 16: try the grace banner and `/account/payment` in a browser; the demo uses `scripts/demo-time-travel.sh <username> renew-due` and `grace-over` (D-95 sets the job to 5 s locally).
- Run 13: try the favorite buttons and `/favorites` in a browser, with a keyboard and a screen reader.
- Run 11: run `scripts/demo-reset.sh` once after pulling (and within ten days before recording) so Hollow Crown of Vael shows "Moves to Premium on …"; an older volume makes that flow check fail.
- Run 10: look at `/profiles` and `/account/profiles` in a browser (layout, keyboard use, screen reader reads the avatars as colours).
1. **CI (required before the demo):** open https://github.com/DebraSalorino/GameFlix/actions.
   The runs for the latest commits should be green in all four matrix jobs, and each run should
   list `sbom-<module>` and `test-reports-<module>` artifacts (phase 5 gate). If a step is red,
   its log names it; the SBOM and Trivy steps are the newest parts (D-55).
2. **Phase 4 gate in a browser** at http://localhost:8081: register (pick region EU), sign in,
   browse and filter, open a game, choose a plan, tick the acknowledgement, Pay, then Play. Also:
   play a tier-3 game on Premium (upgrade message), start a third game on Premium (session
   limit), end a session on the account page, sign out. Judge the look, the keyboard order and
   the error text next to fields.
3. **Phase 1:** paste a token into jwt.io and see the `region` claim (get one with
   `curl -s -H 'Content-Type: application/json' -d '{"email":"...","password":"..."}' localhost:8080/api/auth/login`).
4. **Phase 6:** time the README on a machine or user account that has never built the project.
5. **Before recording (phase 7):** run `scripts/demo-reset.sh` so the database holds only seed
   data ("Ember Wastes Run" is "Leaving soon" for 7 days after the reset; the current database
   also holds many test accounts made by the checks). Consider `SESSION_STALE_SECONDS=1800` in
   `.env` so sessions do not expire mid-demo (D-21).
6. **Review the code** using `docs/walkthroughs/` and `docs/VERIFICATION.md` (the decisions are
   all accepted now; a later change is a new log entry that names the one it replaces). Fill in
   "What Debra changed and why" in `PROMPT_JOURNAL.md`.

## Questions for Debra
- Run 12 search: SPEC-R2 6.4 requires every query word to pass the same level, so "embr was" (one typo, one word start) finds nothing. Should each word be allowed to pass by prefix or by typo (a spec change)?
1. **Carried over from DECISION_LOG.md:** the Module 2 project board, and the Module 3 migrations
   for the 28-table ERD (not in `gameflix-auth-service`).

## Resolved on 2026-12-02 (prompt P-02)
- DRAFT game playable by id: fixed, access rules only for PUBLISHED games (D-63).
- Spring Boot version: keep 4.1.1 with the Tomcat 11.0.29 override (D-54 accepted).
- Catalog tier filter: now "available at tier N", tier ≤ N (D-64 replaces D-35).
- SRS numbers in `docs/KNOWN_LIMITATIONS.md`: filled in from the SRS (supplied by Claude chat).
- `@WebMvcTest` for the E-7 security tests: accepted (D-37).
- SPEC.md section 6 now matches D-63 (access rules only for PUBLISHED games) and D-64 (tier
  filter shows that tier and lower); edited at Debra's request (prompt P-03).
