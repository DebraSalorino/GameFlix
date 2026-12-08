# Build status

A new session starts here. Written by Claude Code at the end of the UX backlog (prompt P-11,
`work/RUN-PROTOCOL.md`, `docs/design/DESIGN.md`).

**Phase in progress:** none. Release 1 (phases 0 to 6), release 2 (runs 01 to 29) and release
2.1, the UX backlog (runs 30 to 37), are done; no run is blocked. Phase 7 (the demo) is Debra's.
**Last updated:** 2026-12-08, documentation review before the demo recording (after P-11, the
cover import `82d852d` and the brand colour change D-128).
**Code state:** release 2.1 on `main`. 1,106 automated tests pass (auth 223, catalog 239,
subscription 271, web 373; `scripts/verify.sh quick` at `20e6a47`). `scripts/flow-check.sh`
passed 165 of 165 in run 37's full `scripts/verify.sh` at `1014d8f`; neither was run again
afterwards, to keep the demo database as it is. The axe gate passes on every public page scanned
in runs 30 to 37. All 100 games have a cover file. The demo database was reset on 2026-12-08
(100 games); the local stack (`gameflix-final`) is running at http://localhost:8081.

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
| 28-release-documents | done: README, runbook, limitations, debt, test report (938 tests), AI disclosure, module READMEs, CHANGELOG 2.0.0, walkthrough index; a fresh clone ran by the README and passed the flow check (145) | `work/done/28-release-documents/result.md`, `docs/evidence/run-28-fresh-clone.txt` |
| 29-follow-ups | done: per-word search ("embr was" finds Ember Wastes Run, D-113); `user_id` indexes (V8) with a new load check, play p99 now passes (D-111); `GAMEFLIX_JOBS_ENABLED` in Compose (D-112) | `work/done/29-follow-ups/result.md`, `docs/evidence/load-check-after-indexes.txt` |
| 30-design-foundation | done: dark theme, self-hosted Bootstrap 5.3.3 and fonts, top bar with account menu, `scripts/screenshots.sh` (D-114, D-117, D-121) | `work/done/30-design-foundation/result.md`, `docs/evidence/screens/30-design-foundation/` |
| 31-catalog-data | done: 100 games and 11 genres from `seed/games.json`, validated; `GET /api/v1/games/rows`; summaries with `slug` and `leavingOn`. **A database from before run 31 keeps its 12 games until `scripts/demo-reset.sh`** (D-115, D-120, D-122, D-123) | `work/done/31-catalog-data/result.md`, `docs/evidence/run-31-catalog-data.txt` |
| 32-cover-art | done: `scripts/import-covers.sh` (top crop, 600 × 800, under 200 KB), ten imported covers, a drawn SVG cover for every other game, alt "<title> cover" (D-116, D-118) | `work/done/32-cover-art/result.md`, `docs/evidence/run-32-cover-art.txt` |
| 33-catalog-page | done: hero, genre chips, rows (Jump back in, New, Last chance, Popular), cover-card fragment, grid of 24 (D-114, D-120) | `work/done/33-catalog-page/result.md`, `docs/evidence/screens/33-catalog-page/` |
| 34-access-explain | done: `GET /api/v1/access-check` explains the five conditions without playing; region display names (V9, D-124) | `work/done/34-access-explain/result.md` |
| 35-game-page | done: game page after the mockup with the "Your access" checklist, leaving notice, More like this (D-125, D-126) | `work/done/35-game-page/result.md`, `docs/evidence/screens/35-game-page/` |
| 36-account-and-plans | done: plans, checkout family, account, profiles, favorites, history and playing pages in the design (D-127) | `work/done/36-account-and-plans/result.md`, `docs/evidence/screens/36-account-and-plans/` |
| 37-admin-and-polish | done: administrator pages, grouped audit rows, remaining pages in panels, no inline styles; documents | `work/done/37-admin-and-polish/result.md`, `docs/evidence/screens/37-admin-and-polish/` |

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
- **No run failed or was blocked.** Every run 01 to 37 passed its full `scripts/verify.sh` before
  it was merged; every review blocker and should-fix finding was fixed (`work/done/*/review.md`).
- **GitHub Actions results are not readable by Claude Code** (`gh` is not installed and the
  repository is private). Debra confirmed on 2026-12-08 that the runs for the latest commits are
  green, the `accessibility` job included.
- **No real browser was used** to judge the pages: checks were done with curl reading the HTML,
  and in run 26 with axe in a headless Chrome (no violations on the five public pages).
- **Performance:** after run 29's indexes the entitlement check passes p99 < 250 ms but still
  misses p95 < 100 ms (116 ms; 109 ms on a second run) under 100 concurrent players (TD-28,
  `docs/PERFORMANCE.md`).
- **"Under 10 minutes" was measured with warm caches only** (31 s in run 28). A first-ever run also
  downloads Maven libraries and Docker images (D-58).

## How to run things locally
- Whole stack from scratch: `scripts/make-env.sh` (only if there is no `.env`), `scripts/build-jars.sh`,
  `docker compose up --build -d --wait`, then http://localhost:8081
- The single definition of done: `scripts/verify.sh` (or `scripts/verify.sh quick` for tests only)
- Fresh demo data (deletes this project's database volume): `scripts/demo-reset.sh`
- Stop / start without losing data: `docker compose down` / `docker compose up -d`
- Demo aid: `scripts/demo-time-travel.sh <username> renew-due | grace-over | deletion-due`
- Accessibility gate on saved axe JSON: `scripts/a11y-gate.sh <files>`; load check: `java tools/LoadCheck.java`
- Run one service outside Docker: `scripts/with-env.sh catalog ./mvnw spring-boot:run`
- The administrator: `admin@gameflix.test`, password = `ADMIN_PASSWORD` in `.env`; pages under `/admin`
- Operations (logs, roll back to a tag, rotate the signing key): `docs/RUNBOOK.md`

## For Debra to check in a browser (and before the demo)
1. **Done (Debra, 2026-12-08): the CI runs for the latest commits are green.** To check again, open https://github.com/DebraSalorino/GameFlix/actions. The
   runs for the latest commits should be green in all four `build` matrix jobs (each listing
   `sbom-<module>` and `test-reports-<module>` artifacts) **and in the new `accessibility` job on GitHub Actions**
   (run 26), which should list an `accessibility-results` artifact. If a step is red, its log names it.
2. **A browser walk-through of each release 2 page** at http://localhost:8081 (keyboard and screen
   reader too): "Who's playing?" (`/profiles`) and `/account/profiles` (run 10); favorites buttons
   and `/favorites` (run 13); `/history`, and "Popular on GameFlix" after a search that finds nothing (run 14); the account page's plan
   status, billing history, cancel, password and consent (runs 07, 15); `/plans` and the upgrade
   page (run 17); a playing page kept open for a few minutes, the heartbeat (run 18); the grace
   banner and `/account/payment` with `scripts/demo-time-travel.sh <username> renew-due` and
   `grace-over` (run 16); `/account/export` (run 23); `/account/delete` and `/account/recover`
   (run 24); "Moves to Premium on …" on Hollow Crown of Vael (run 11); as the administrator,
   `/admin/games`, `/admin/accounts` and `/admin/audit` (runs 20 to 22).
3. **The redesigned pages (runs 30 to 37), at desktop and phone width (375px):** the catalog
   page `/` (hero, chips, rows, grid); a game page `/games/5` signed out, as a Premium subscriber
   (the "Your access" checklist) and as an Essential subscriber (the Plan line "Not met"); `/plans`
   (three panels, "Current plan"); `/checkout`, the upgrade page, `/account/payment` and the
   cancel confirmation (order summary); `/account` (five panels); `/profiles` (96px tiles) and
   `/account/profiles`; `/favorites` and `/history` (cover cards, a gone game greyed, the empty
   states); a playing page (cover, start time, heartbeat line); `/login`, `/register`,
   `/account/recover`, `/account/delete` and the "being deleted" page with its code,
   `/account/export` and a used export link (the "no longer works" page), 16 sign-in attempts
   for one email within 15 minutes (the "Please wait" page), deleting a profile on `/account/profiles`, an unknown address
   (the 404 page) and a service stopped with `docker compose stop catalog-service` (the error page);
   as the administrator, `/admin` (three link panels), `/admin/games` and a game (cover, "Danger
   zone"), `/admin/games/new`, `/admin/accounts` and an account, `/admin/audit` (rows of one
   request grouped, "Details" opens). Check focus outlines and text size, and that nothing
   overlaps on a phone.
4. **Accessibility "needs review":** axe could not judge the contrast of the select boxes on `/`,
   `/plans` and `/register` (Bootstrap's arrow image); look at them (`docs/evidence/run-26-accessibility-gate.txt`).
5. **Before recording:** **done (2026-12-08): the demo database was reset**
   (`scripts/demo-reset.sh`; do not run the full `scripts/verify.sh` or `scripts/flow-check.sh` before
   recording, because they add test accounts; Hollow Crown's tier change is 10 days after the
   reset). Still to decide: consider `SESSION_STALE_SECONDS=1800` in `.env` so sessions
   do not expire mid-demo (D-21).
6. **Phase 1 (release 1):** paste a token into jwt.io and see the `region`, `kid` and `profileId` claims.
7. **Time the README** on a machine or user account that has never built the project (cold caches).
8. **Review the decisions:** most of D-67 to D-110 are "Pending review" in `DECISION_LOG.md` (D-67 to D-78
   from Claude chat's plan, D-80 to D-110 from Claude Code's runs), and so are D-121 to D-127
   (Claude Code, runs 30 to 37) and D-129 (Claude chat's choice among several cover images). Review the code using
   `docs/walkthroughs/README.md` and `docs/VERIFICATION.md`, and fill in "What Debra changed and why"
   in `PROMPT_JOURNAL.md` (P-05 to P-09 included).

## Questions for Debra
1. **Carried over from DECISION_LOG.md:** the Module 2 project board, and the Module 3 migrations
   for the 28-table ERD (not in `gameflix-auth-service`).
2. **D-121:** the top bar's profile chip shows the avatar and name only, not the plan name. Keep?
3. **D-122:** the featured game on a fresh reset is Saltglass (the visible game leaving soonest),
   not Ember Wastes Run as run 33's example says. Keep the rule, or pin Ember for the demo?
4. **D-123:** the seed schedules three tier changes (Hollow Crown of Vael, Cinder Crown,
   Rustline), not one; SPEC-R2 has notes. Accept?
5. **D-124:** region names ("the United States", …) live in a new column
   `region_currency.display_name` (migration V9). Accept?
6. **D-125 to D-127:** the catalog and game pages make more service calls than their ideas'
   budgets; the game page's short sentences and moved favorite button; the "Sessions" heading
   and 640px narrow pages. All "Pending review".
7. **Covers: done (Debra, 2026-12-08, commit `82d852d`).** All 100 games have a cover file: 66
   painted with ChatGPT, 34 filler covers generated by Claude (chat) (D-130), and a wide Saltglass
   image. Still open: D-129, where Claude (chat) chose one of several images for some games; keep
   its choices?

## Resolved on 2026-12-07 (prompt P-10, run 29)
- Search: each query word may match by word start or by typo on its own; the score is the lowest
  level any word needed; "embr was" finds Ember Wastes Run. SPEC-R2 6.4 updated (D-113).
- Performance: `user_id` indexes added (V8); play start p95 116 ms, p99 159 ms (p99 now
  passes, and growth no longer slows it); p95 < 100 ms still missed (`docs/PERFORMANCE.md`, D-111).
- Jobs switch: `GAMEFLIX_JOBS_ENABLED` is passed by `compose.yaml` to auth and subscription,
  default true; the comments are corrected (D-112).

## Resolved on 2026-12-02 (prompt P-02)
- DRAFT game playable by id: fixed, access rules only for PUBLISHED games (D-63).
- Spring Boot version: keep 4.1.1 with the Tomcat 11.0.29 override (D-54 accepted).
- Catalog tier filter: now "available at tier N", tier ≤ N (D-64 replaces D-35).
- SRS numbers in `docs/KNOWN_LIMITATIONS.md`: filled in from the SRS (supplied by Claude chat).
- `@WebMvcTest` for the E-7 security tests: accepted (D-37).
- SPEC.md section 6 now matches D-63 (access rules only for PUBLISHED games) and D-64 (tier
  filter shows that tier and lower); edited at Debra's request (prompt P-03).
