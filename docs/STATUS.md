# Build status

A new session starts here. Updated at the end of every phase.

**Phase in progress:** 5 (Stack and pipeline, SPEC section 9)
**Last updated:** 2026-12-02, end of phase 4

## Done
| Phase | Result | Evidence |
|---|---|---|
| 0 Setup | `auth-service/` copied; 17 of 17 tests pass against the Compose MySQL (port 3307). | `docs/evidence/phase-0.txt` |
| 1 Auth | Region on account and token, nullable email, admin seed, legacy endpoints. 23 of 23 tests pass (16 integration, 7 Mockito). The four legacy bodies match byte for byte with curl; the decoded token shows `region`. | `docs/evidence/phase-1.txt` |
| 2 Catalog | Games, genres, search/filter/paging, detail, access rules, seed data. 8 of 8 tests pass with no MySQL and no environment variables. `GET /api/v1/games?q=` returns the 10 visible seeded games. | `docs/evidence/phase-2.txt` |
| 3 Subscription | Plans, checkout, payment confirmation, current subscription, access decision, sessions. 13 of 13 tests pass with no MySQL. All five reason codes, a 201 grant and a 503 with Catalog stopped produced with curl. | `docs/evidence/phase-3.txt` |
| 4 Frontend | All pages of SPEC section 8. 7 of 7 unit tests pass. Register, sign in, browse, subscribe, play, sessions, 401 redirect and 503 error page driven with curl: 34 of 34 checks pass. One bug found and fixed (model name `session`). | `docs/evidence/phase-4.txt` |

## Failed or not done
- GitHub Actions results cannot be checked from this Mac: the `gh` command is not installed.

## How to run things locally
- Start MySQL: `docker compose up -d mysql`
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

## Questions for Debra
- The access decision (SPEC section 7) does not look at a game's `status`, and `/access-rules`
  returns rules for hidden games. So the DRAFT game "Frostline Siege Works" (id 8) can be
  played through the API by a Premium user who knows its id. Should a sixth condition refuse
  non-PUBLISHED games, or should the DRAFT seed game get a license that has not started? (D-41)
- Catalog's `tier` filter shows games that need exactly that tier (D-35). Would you rather it
  show every game a plan includes (tier ≤ value)?
