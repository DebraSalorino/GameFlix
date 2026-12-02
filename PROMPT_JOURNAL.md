# Prompt Journal: GameFlix final build

One entry per prompt Debra gives Claude Code. The prompt journal of the earlier
Auth Service work is kept in `auth-service/PROMPT_JOURNAL.md`.

## P-01 · 2026-12-02 · Kickoff (unattended run, D-25)

**Prompt:** "Read docs/KICKOFF_PROMPT.md and do what it says." The kickoff prompt
(`docs/KICKOFF_PROMPT.md`) says: read `CLAUDE.md` and `docs/SPEC.md` in full and follow the
"Unattended run" section; create `.env` without displaying it; use only this project's Compose
MySQL (host port 3307), including for the auth integration tests; copy
`../gameflix-auth-service` into `auth-service/` without `.git`, `.env` or
`application-local.properties`, never modify the original and never touch `../gameflix`; then
work through SPEC section 10, phases 0 to 6, committing and pushing after each, and finish by
writing `docs/STATUS.md`.

**What was produced:** phases 0 to 6 in eight commits on `main` (`fff48c7` to the final
documents commit): `auth-service` copied and extended (region, legacy endpoints, admin seed);
`catalog-service`, `subscription-service` and `web-frontend` built from SPEC sections 6 to 8;
`compose.yaml`, CI with SBOM and Trivy gate, scripts; README, four ADRs, test report, AI
disclosure, known limitations, technical debt, verification notes, one walkthrough per feature,
and gate evidence for every phase in `docs/evidence/`. 51 tests pass. Decisions D-27 to D-62 in
`DECISION_LOG.md`, all "Pending review". Results, open checks and questions: `docs/STATUS.md`.

**What Debra changed and why:**
