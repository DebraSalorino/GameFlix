# Review: 26-accessibility-gate

Independent review of `git diff main...run/26-accessibility-gate` against `spec.md`, `idea.md` and
`docs/conventions.md`. Reviewer ran `acceptance.sh` (44 passed, 0 failed), `LoginPageWebTest`
(2 run, 0 failures) and the gate against hand-made bad inputs.

**Verdict: no blockers.** Two should-fix items, both about the gate claiming to fail closed when
it does not in every case.

## What was checked and holds

- **CI on `ubuntu-latest` (Ubuntu 24.04 image readme, fetched today).** Default Node is 22.23.5.
  `@axe-core/cli@4.14.1`, `commander@15` and `selenium-webdriver@4.50` need Node >= 22.12, so that
  is met. Chrome and ChromeDriver are both 158.0.8127.88. `CHROMEWEBDRIVER=/usr/local/share/chromedriver-linux64`
  holds `chromedriver`, so `$CHROMEWEBDRIVER/chromedriver` is right. Docker Compose v2 is 2.38.2,
  which supports `--wait` and `--wait-timeout`.
- **npx.** The package has exactly one bin (`axe` -> `dist/src/bin/cli.js`), so `npx --yes @axe-core/cli@4.14.1`
  runs it. The repo has no `package.json` and no `axe.js` that could take precedence.
- **`CHROMEDRIVER_SKIP_DOWNLOAD`.** In `chromedriver@154.0.0` (the version `~154.0.0` resolves to),
  `install.js` reads `process.env.CHROMEDRIVER_SKIP_DOWNLOAD === 'true'` and exits 0. `require("chromedriver")`
  only builds a path, so it does not fail when nothing was downloaded. `--chromedriver-path` takes
  priority over that path (`webdriver.js`).
- **`--chrome-options="headless=new,no-sandbox"`.** The CLI splits the value on `,` and `;` and
  passes each part to `Options.addArguments`. ChromeDriver accepts switches with or without `--`.
  The CLI also calls `options.headless()`, so headless mode is set twice, which does no harm.
  `no-sandbox` is needed on 24.04 because AppArmor restricts unprivileged user namespaces.
- **`--dir a11y-results --save axe_login.json`.** `saveOutcome` joins `cwd/dir/filename`, so this
  writes `a11y-results/axe_login.json`, which matches the gate's `a11y-results/*.json`. Without
  `--exit`, the CLI exits 0 when it finds violations, so the gate makes the decision. The CLI exits
  1 or 2 when the driver fails or a script times out. The step runs under `bash -e`, so the job then
  fails before the gate step.
- **Fresh runner.** `make-env.sh`, `build-jars.sh` and every `mvnw` are mode 100755 in git
  (`git ls-files -s`). `compose.yaml` only needs `.env` (which `make-env.sh` writes),
  `docker/mysql-init/01-schemas.sh` (tracked) and the JARs. All five services have health checks,
  and none exits on its own, so `--wait` works. `DataSeeder` seeds game 1 as PUBLISHED on an
  empty database, so `/games/1` exists in CI.
- **Build job.** The diff deletes no line from `ci.yml`, so the matrix job is unchanged. All 9
  `uses:` lines are pinned to 40-character hashes with `# vX` comments. No new action is added.
  The top-level `permissions: contents: read` stays.
- **Gate behaviour.** Exit 2 with no arguments. Exit 1 for a missing file, invalid JSON, `{}`,
  `[]` and an unmatched glob. Filenames with spaces work because every expansion is quoted. Query
  strings and fragments stay in the path. Several JSON documents in one file are handled.
  `set -u` causes no problem.
- **login.html / LoginPageWebTest.** `#login-error` is always rendered and empty without an error.
  The register and checkout pages already use this pattern. The test covers both the empty state
  and the error state, and no other test expected the element to be absent.
- **flow-check `check_a11y_gate`.** It only adds checks. `local` is declared before the
  assignment, so `$?` holds the gate's exit code. It does not change or remove any existing check.
- **Records.** D-76 and D-77 exist and mean what the new rows say they mean. TD-27,
  KNOWN_LIMITATIONS, CHANGELOG, D-109 and the STATUS "for Debra to check" line match the code. The
  local-scan JSON shows 0 violations on all five pages and 1/0/0/1/1 needs-review items, which
  matches `run-26-accessibility-gate.txt`. The scan JSON contains no CSRF token or secret.

## Findings

1. **should-fix: the gate passes when jq fails partway through a file.**
   `scripts/a11y-gate.sh:42` only checks that the file is a non-empty array, and `:54` reads jq's
   output through process substitution, which ignores jq's exit status. Reproduced:
   - `[{}]` prints a jq error, then `PASS`, exit 0.
   - `[{"url":"http://x/","violations":null}]` gives exit 0.
   - `[1]` gives exit 0.
   - `[{"url":"http://x/","violations":[{"id":"ok","impact":"minor"}]},{"violations":[{"id":"bad","impact":"serious"}]}]`
     gives exit 0. **A serious violation is hidden** because the result has no `url`.

   Real axe output always has `url` and `violations`, so CI is not at risk today. But the script's
   header and the spec say "fails closed", and as written that is not true.

   Fix: make the line-42 check validate the structure.
   ```bash
   if ! jq -e 'type == "array" and length > 0 and all(.[];
         type == "object" and (.url | type) == "string" and (.violations | type) == "array")' \
         "$file" > /dev/null 2>&1; then
   ```
   Then add `[{}]` and the hidden-serious case to `acceptance.sh` (AC-3).

2. **should-fix: an error page is scanned as if it were the real page.**
   `.github/workflows/ci.yml:186-193`. Selenium does not check HTTP status. If `/games/1` (or any
   page) returns 404, 502 or 503, axe scans the small error page, probably finds nothing, and the
   gate passes without scanning the real page. `ServiceErrorHandler` sets 404, 502 or 503 on its
   error pages, so a status check will catch this.

   Fix: put `curl -fsS -o /dev/null "http://localhost:8081$page"` as the first line inside the
   loop. It fails the step on any non-2xx status.

3. **nit: an impact other than the four expected values counts as not blocking.**
   `scripts/a11y-gate.sh:49`. A `null` impact or a different case such as `"Serious"` is listed as
   not blocking. axe always writes one of the four lowercase values on a violation, and the spec
   says lesser findings are listed only, so this matches the spec. Optional: mention it in the
   header comment so Debra can explain it on camera.

4. **nit: the job has no time limit and no logs on failure.**
   `.github/workflows/ci.yml:150`. Add `timeout-minutes: 30`, which is enough for the JAR build
   plus the 300 s wait. After the gate, add a step with `if: failure()` that runs
   `docker compose ps && docker compose logs --no-color --tail=200`. That way a red job shows why
   the stack failed, which matters because Debra reads CI results by hand. Spring logs do not
   print the `.env` values.

5. **nit: the fixtures are hand-written but look like scanner output.**
   `docs/evidence/a11y/serious-fixture.json:3` and `:16` (same in `moderate-fixture.json`) say
   axe-core `4.11.0`, while the pinned version is 4.14.1. They also sit in `docs/evidence/` next to
   real scan output. Fix: say in `run-26-accessibility-gate.txt` and the walkthrough that the two
   fixtures are hand-written test input, or change the version to 4.14.1.

6. **nit: the empty error paragraph adds space on a fresh sign-in page.**
   `web-frontend/src/main/resources/templates/login.html:29`. The empty `<p>` keeps Bootstrap's
   1rem bottom margin, so a fresh sign-in page has an extra gap above the button. This is visual
   only. Fix (optional): `th:classappend="${formError == null} ? 'mb-0'"`.

7. **nit: the scan evidence is large.**
   `docs/evidence/a11y/local-scan/` is 884 KB (about 28k lines). Optional: keep only `url`,
   `violations` and `incomplete` with jq, or leave it as is.

8. **nit: one claim in the evidence has no saved scan behind it.**
   `docs/evidence/run-26-accessibility-gate.txt:3` says `/login` had a needs-review
   `aria-valid-attr-value` item before the fix, but no scan from before the fix was saved. Fix:
   either say that it was observed and not saved, or save that scan as well.
   `docs/VERIFICATION.md` points to `work/done/26-.../acceptance.sh`, which is correct only after
   the run folder is moved, as the protocol does.

No other findings. The spec criteria AC-1 to AC-8 are met. AC-9 (full verify) was not run in
this review.

## Fixes (Claude Code, after the review)
- Should-fix 1: fixed. The gate also requires every result to be an object with a text `url` and a
  `violations` list; four new acceptance checks (`[{}]`, `[1]`, `violations: null`, a result without
  `url` holding a critical violation) all exit 1. Acceptance 48/48.
- Should-fix 2: fixed. The CI job runs `curl -fsS` on each page before scanning it.
- Nits: impact rule explained in the script; `timeout-minutes: 30` and a `docker compose logs` step on
  failure; fixtures marked as hand-written test input (engine version 4.14.1); `#login-error` is a
  `div` with a bottom margin only when it holds a message (no gap otherwise); the pre-fix `/login`
  scan saved as `docs/evidence/a11y/before-fix-login.json`. The local-scan JSON is kept whole (the
  idea asks for the JSON as evidence).
