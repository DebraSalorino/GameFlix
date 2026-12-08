# Result: 26-accessibility-gate

**Done.** `scripts/a11y-gate.sh` (bash and jq) reads axe JSON results and exits 1 on any critical or
serious violation, printing `<rule> (<impact>) on <page>`; it fails closed on a missing, broken or
empty result. A new CI job `accessibility` builds the JARs, starts the stack with `--wait`, checks
each page answers 200, scans `/`, `/login`, `/register`, `/plans` and `/games/1` with the pinned
`@axe-core/cli@4.14.1`, runs the gate and uploads the JSON. The `build` matrix is unchanged; no new
action (D-109). `login.html` now always renders `#login-error`, so the fields' `aria-describedby`
never names a missing element.

- Node is installed on this Mac: a local scan of the five pages found **no violations** (JSON in
  `docs/evidence/a11y/local-scan/`; seven axe "needs review" items, all select-box contrast over
  Bootstrap's arrow image, listed in the evidence for a human look).
- Acceptance: 48/48 (`acceptance.sh`); `LoginPageWebTest` 2; flow check `check_a11y_gate` (2).
- Final `scripts/verify.sh` (full): PASS, `TOTAL: 145 passed, 0 failed`, `VERIFY FULL: PASS`.
- Review: 0 blockers, 2 should-fix, 6 nits; all fixed (`review.md`).
- Evidence: `docs/evidence/run-26-accessibility-gate.txt`, `docs/evidence/a11y/`.

## Known gaps
- **The CI job has not been seen running**: Claude Code cannot read GitHub Actions. Debra must check it
  (docs/STATUS.md).
- Signed-in and administrator pages are not scanned (D-77, TD-27).

## Other ideas (not built)
- Fail on axe "needs review" contrast items after a manual check; scan signed-in pages with a scripted browser.
