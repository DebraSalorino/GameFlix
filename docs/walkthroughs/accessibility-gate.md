# Walkthrough: the accessibility gate (run 26)

SPEC-R2 9.2, 9.4; REQ-USA-001, 007; D-77.

| Step | File · step | What happens |
|---|---|---|
| 1 | `.github/workflows/ci.yml` job `accessibility` · checkout, JDK 21 | Same pinned actions as the `build` matrix, which is unchanged. |
| 2 | `scripts/make-env.sh`, `scripts/build-jars.sh` | A throwaway `.env` with random secrets, then the four JARs, exactly as the README does it. |
| 3 | `docker compose up --build -d --wait` | The whole stack; `--wait` returns when every container is healthy. |
| 4 | "Scan the public pages with axe" | `npx @axe-core/cli@4.14.1` (pinned) opens `/`, `/login`, `/register`, `/plans` and `/games/1` in the runner's headless Chrome, with the runner's matching chromedriver (`$CHROMEWEBDRIVER`), and saves one JSON per page in `a11y-results/`. |
| 5 | `scripts/a11y-gate.sh a11y-results/*.json` | jq lists every violation as `<rule> (<impact>) on <path>`; any `critical` or `serious` → exit 1 (job red); `moderate`/`minor` are only listed. A missing, broken or empty result file is also exit 1 (fail closed). |
| 6 | "Upload the scan results" | Artifact `accessibility-results`, also when the gate failed. |

Example: `scripts/a11y-gate.sh docs/evidence/a11y/serious-fixture.json` prints
`image-alt (critical) on /` and exits 1; the moderate fixture exits 0. `scripts/flow-check.sh`
(`check_a11y_gate`) runs both on every `scripts/verify.sh`.

Locally (Node installed): `npm install @axe-core/cli@4.14.1 chromedriver@<your Chrome major>` in a
folder outside the repo, then the same command with `--chromedriver-path`; results of one scan are
in `docs/evidence/a11y/local-scan/` and `docs/evidence/run-26-accessibility-gate.txt`.

Fixed by this run: `login.html` always renders `#login-error` (empty without an error), so the
fields' `aria-describedby` never names a missing element.

Not scanned: signed-in and administrator pages (D-77, TD-27).
