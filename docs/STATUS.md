# Build status

A new session starts here. Updated at the end of every phase.

**Phase in progress:** 6 (Documents, SPEC section 10)
**Last updated:** 2026-12-02, end of phase 5 (feature freeze)

## Done
| Phase | Result | Evidence |
|---|---|---|
| 0 Setup | `auth-service/` copied; 17 of 17 tests pass against the Compose MySQL (port 3307). | `docs/evidence/phase-0.txt` |
| 1 Auth | Region on account and token, nullable email, admin seed, legacy endpoints. 23 of 23 tests pass (16 integration, 7 Mockito). The four legacy bodies match byte for byte with curl; the decoded token shows `region`. | `docs/evidence/phase-1.txt` |
| 2 Catalog | Games, genres, search/filter/paging, detail, access rules, seed data. 8 of 8 tests pass with no MySQL and no environment variables. `GET /api/v1/games?q=` returns the 10 visible seeded games. | `docs/evidence/phase-2.txt` |
| 3 Subscription | Plans, checkout, payment confirmation, current subscription, access decision, sessions. 13 of 13 tests pass with no MySQL. All five reason codes, a 201 grant and a 503 with Catalog stopped produced with curl. | `docs/evidence/phase-3.txt` |
| 4 Frontend | All pages of SPEC section 8. 7 of 7 unit tests pass. Register, sign in, browse, subscribe, play, sessions, 401 redirect and 503 error page driven with curl: 34 of 34 checks pass. One bug found and fixed (model name `session`). | `docs/evidence/phase-4.txt` |
| 5 Stack and pipeline | Compose runs MySQL + 4 apps, all healthy and non-root. A clean clone ran by `scripts/demo-reset.sh` in 29 s (warm caches) and passed every check. CI workflow written and pushed. Trivy gate failed first on 4 CRITICAL Tomcat CVEs; fixed with Tomcat 11.0.29; now passes. SBOMs made. **CI result not verified** (no `gh`). | `docs/evidence/phase-5.txt` |

## Failed or not done
- GitHub Actions results cannot be checked from this Mac: the `gh` command is not installed and
  the repository is private. Whether the CI runs are green is unknown (see "For Debra to check").

## How to run things locally
- Whole stack: `scripts/build-jars.sh && docker compose up --build -d`, then http://localhost:8081
- Fresh demo data: `scripts/demo-reset.sh` (deletes this project's database volume)
- Start MySQL only: `docker compose up -d mysql`
- Run a module's tests with the `.env` values loaded: `scripts/with-env.sh auth ./mvnw test`
  (Catalog and Subscription tests need neither MySQL nor `.env`: `cd catalog-service && ./mvnw test`)
- Run a service locally: `scripts/with-env.sh catalog ./mvnw spring-boot:run` (auth, catalog,
  subscription; ports 8080, 8082, 8083)

## For Debra to check
- Phase 1: paste a token into the JWT debugger (jwt.io) and confirm the `region` claim. The
  decoded payload is already in `docs/evidence/phase-1.txt`; get a fresh token with
  `curl -s -H 'Content-Type: application/json' -d '{"email":"...","password":"..."}' localhost:8080/api/auth/login`.

- Phase 4 gate: in a browser at http://localhost:8081, register (pick region EU), sign in,
  browse and filter, open a game, choose a plan, tick the acknowledgement, Pay, then Play.
  Also try: Play a tier-3 game on Premium (upgrade message), a third game at once (session
  limit), and sign out. curl already passed these (`docs/evidence/phase-4.txt`), but the look
  and the keyboard/screen-reader use are for you to judge.

- Phase 5: open https://github.com/DebraSalorino/GameFlix/actions and check that the runs for the
  phase 5 and 6 commits are green, and that each run lists `sbom-<module>` artifacts. If a step
  is red, its log says which; the most likely spots are the SBOM and Trivy steps (D-55).
- Phase 5/6: the clean-clone run was timed with warm caches only (D-58). On a machine (or user
  account) that has never built the project, time the README's steps.

## Questions for Debra
- The access decision (SPEC section 7) does not look at a game's `status`, and `/access-rules`
  returns rules for hidden games. So the DRAFT game "Frostline Siege Works" (id 8) can be
  played through the API by a Premium user who knows its id. Should a sixth condition refuse
  non-PUBLISHED games, or should the DRAFT seed game get a license that has not started? (D-41)
- Trivy failed the build on four CRITICAL CVEs in the Tomcat that Spring Boot 4.1.1 brings. I
  overrode only Tomcat (11.0.29) to keep Boot at 4.1.1 as CLAUDE.md says (D-54). Would you rather
  move all four modules to Spring Boot 4.1.3?
- Catalog's `tier` filter shows games that need exactly that tier (D-35). Would you rather it
  show every game a plan includes (tier ≤ value)?
