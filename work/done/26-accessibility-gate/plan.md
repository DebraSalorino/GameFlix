# Plan: 26-accessibility-gate

1. Acceptance checks (subagent): `acceptance.sh` (gate exit codes and messages on the fixtures and
   bad input, YAML parse and job content, build job unchanged, pins) and a web test for AC-6. The
   fixtures are part of the tests. Confirm they fail. Commit.
2. `scripts/a11y-gate.sh`. Gate checks pass.
3. `login.html`: `#login-error` always present. Web test passes.
4. The `accessibility` job in `.github/workflows/ci.yml`.
5. `scripts/flow-check.sh`: `check_a11y_gate`.
6. Local scan of the five pages (Node 24, `@axe-core/cli@4.14.1`, chromedriver matching Chrome 158,
   installed in the session scratchpad, not in the repo); JSON into `docs/evidence/a11y/`; gate on it.
7. Records: walkthrough `accessibility-gate.md`, VERIFICATION, TECH_DEBT (signed-in pages not
   scanned), KNOWN_LIMITATIONS, CHANGELOG, web-frontend README, STATUS. Full verify, review, merge.
