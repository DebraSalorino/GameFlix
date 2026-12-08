# Accessibility gate

## Goal
Scan the public pages with axe in CI and fail on critical or serious violations (REQ-USA-001,
007). SPEC-R2 section 9.2.

## Who it is for
Users of assistive technology; the course's accessibility expectations.

## Behavior
- A new CI job `accessibility` in `.github/workflows/ci.yml`: check out, Java 21,
  `scripts/make-env.sh`, `scripts/build-jars.sh`, `docker compose up --build -d --wait`, then
  run the axe command-line scanner at a pinned version against `/`, `/login`, `/register`,
  `/plans` and `/games/1`, saving JSON; upload the JSON as an artifact.
- `scripts/a11y-gate.sh <json files>` exits 1 when any violation has impact `critical` or
  `serious`, printing each rule id and page; exits 0 otherwise, listing lesser findings.
- Example: an image with no `alt` on `/` → the script prints `image-alt (critical) on /` and
  exits 1.
- Fix whatever the scan reports in the templates.

## Out of scope
Signed-in pages (D-77). Manual WCAG review. A scripted browser that signs in.

## Constraints
The existing four-module matrix and all its steps stay unchanged. Pin every new action to a
full commit hash with its release in a comment; keep `permissions: contents: read`. The gate
script uses `bash` and `jq` only. If Node is not installed on this Mac, the scan cannot be
run locally: say so in `result.md` and `docs/STATUS.md`, and test the gate script with saved
fixture JSON.

## Depends on
22-audit-viewer, 24-account-deletion.

## Done when
1. `scripts/verify.sh` passes.
2. `scripts/a11y-gate.sh` exits 1 on a fixture with one serious violation and 0 on a fixture
   with only moderate ones (both fixtures committed under `docs/evidence/a11y/`).
3. The workflow file parses as YAML and the new job lists the five pages.
4. If Node is available: a local scan of the five pages reports no critical or serious
   violation, with the JSON saved as evidence.
5. `docs/STATUS.md` lists "check the accessibility job on GitHub Actions" for Debra, since
   the run cannot read CI results.
