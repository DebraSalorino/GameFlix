# Spec: 26-accessibility-gate

SPEC-R2 9.2, 9.4; REQ-USA-001, 007; D-77 (public pages only). Every criterion traces to `idea.md`.

## Contract

| Item | Shape |
|---|---|
| `scripts/a11y-gate.sh <json files...>` | bash and jq only. Each file is the JSON the axe command-line scanner saves with `--save` (an array of results, each with `url` and `violations[]` holding `id`, `impact`, `nodes`). For every violation prints `<rule id> (<impact>) on <path>`, where `<path>` is the result's URL without scheme and host (`/` when empty). Critical and serious ones are printed under "Blocking", lesser ones under "Not blocking (listed only)". Exit 1 when any violation is `critical` or `serious`; exit 0 otherwise (with "no critical or serious violations"). Exit 2 (usage) with no arguments; exit 1 when a file is missing, is not valid JSON, or holds no results (fail closed: a scan that produced nothing must not pass). |
| `docs/evidence/a11y/serious-fixture.json` | One result for `http://localhost:8081/` with one violation `image-alt` impact `critical` and one `color-contrast` impact `serious`. |
| `docs/evidence/a11y/moderate-fixture.json` | One result for `http://localhost:8081/plans` with only `moderate` and `minor` violations. |
| `.github/workflows/ci.yml` job `accessibility` | `runs-on: ubuntu-latest`; steps: checkout and setup-java (Java 21) with the same pinned hashes as the `build` job; `scripts/make-env.sh`; `scripts/build-jars.sh`; `docker compose up --build -d --wait`; the axe CLI `@axe-core/cli@4.14.1` (pinned) against `http://localhost:8081` + `/`, `/login`, `/register`, `/plans`, `/games/1`, one JSON per page in `a11y-results/`, using the runner's own matching chromedriver (`$CHROMEWEBDRIVER`); `scripts/a11y-gate.sh a11y-results/*.json`; upload `a11y-results/` as artifact `accessibility-results` (`if: always()`, the same pinned upload-artifact). The `build` matrix job is unchanged; top-level `permissions: contents: read` stays. No new action is added (Node and Chrome are on the runner image). |
| `login.html` | `#login-error` is always rendered (empty without an error), so the fields' `aria-describedby="login-error"` never points at a missing id (axe "needs review" item `aria-valid-attr-value` on `/login`). |

## Acceptance criteria

- **AC-1** `scripts/a11y-gate.sh docs/evidence/a11y/serious-fixture.json` exits 1 and prints
  `image-alt (critical) on /` and `color-contrast (serious) on /` (idea "Behavior" 3, "Done when" 2).
- **AC-2** `scripts/a11y-gate.sh docs/evidence/a11y/moderate-fixture.json` exits 0 and lists the
  moderate and minor findings with their page `/plans` ("Done when" 2).
- **AC-3** No arguments → exit 2; a missing file, invalid JSON, or `[]` → exit 1.
- **AC-4** `.github/workflows/ci.yml` parses as YAML; job `accessibility` exists and names the five
  pages; the `build` job is byte-for-byte unchanged; every `uses:` is pinned to a 40-character hash
  with a release comment; `permissions: contents: read` ("Done when" 3; "Constraints").
- **AC-5** Node is on this Mac: a local scan of the five pages with `@axe-core/cli@4.14.1` reports no
  critical or serious violation; the JSON is saved in `docs/evidence/a11y/` and passes the gate
  ("Done when" 4).
- **AC-6** `/login` without an error renders an element with id `login-error`
  (`web-frontend` web test).
- **AC-7** `scripts/flow-check.sh` gains a check that runs the gate on both fixtures (expects 1 and 0).
- **AC-8** `docs/STATUS.md` asks Debra to check the accessibility job on GitHub Actions ("Done when" 5).
- **AC-9** `scripts/verify.sh` passes (full).
