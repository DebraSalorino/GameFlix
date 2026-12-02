# Build status

A new session starts here. Updated at the end of every phase.

**Phase in progress:** 1 (Auth changes, SPEC section 5)
**Last updated:** 2026-12-02, end of phase 0

## Done
| Phase | Result | Evidence |
|---|---|---|
| 0 Setup | `auth-service/` copied; 17 of 17 tests pass against the Compose MySQL (port 3307). | `docs/evidence/phase-0.txt` |

## Failed or not done
- GitHub Actions results cannot be checked from this Mac: the `gh` command is not installed.

## How to run things locally
- Start MySQL: `docker compose up -d mysql`
- Run a module's tests with the `.env` values loaded: `scripts/with-env.sh auth ./mvnw test`

## For Debra to check
- Nothing yet.

## Questions for Debra
- None yet.
