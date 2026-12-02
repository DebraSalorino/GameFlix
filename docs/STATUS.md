# Build status

A new session starts here. Updated at the end of every phase.

**Phase in progress:** 2 (Catalog, SPEC section 6)
**Last updated:** 2026-12-02, end of phase 1

## Done
| Phase | Result | Evidence |
|---|---|---|
| 0 Setup | `auth-service/` copied; 17 of 17 tests pass against the Compose MySQL (port 3307). | `docs/evidence/phase-0.txt` |
| 1 Auth | Region on account and token, nullable email, admin seed, legacy endpoints. 23 of 23 tests pass (16 integration, 7 Mockito). The four legacy bodies match byte for byte with curl; the decoded token shows `region`. | `docs/evidence/phase-1.txt` |

## Failed or not done
- GitHub Actions results cannot be checked from this Mac: the `gh` command is not installed.

## How to run things locally
- Start MySQL: `docker compose up -d mysql`
- Run a module's tests with the `.env` values loaded: `scripts/with-env.sh auth ./mvnw test`

## For Debra to check
- Phase 1: paste a token into the JWT debugger (jwt.io) and confirm the `region` claim. The
  decoded payload is already in `docs/evidence/phase-1.txt`; get a fresh token with
  `curl -s -H 'Content-Type: application/json' -d '{"email":"...","password":"..."}' localhost:8080/api/auth/login`.

## Questions for Debra
- None yet.
