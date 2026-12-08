# AI disclosure

**Student:** Debra Salorino · **Course:** HCDD 412, Penn State · **Project:** GameFlix final build

## Which AI tools were used, and for what

| Tool | Used for |
|---|---|
| Claude (Anthropic), in the claude.ai chat | Turning Debra's SRS, user stories, architecture, endpoint and ERD documents into `docs/SPEC.md` and `CLAUDE.md`; earlier course deliverables and the decision log (decisions D-01 to D-26). |
| Claude Code (Anthropic), on Debra's Mac | Writing, building and testing the code in this repository from `docs/SPEC.md`, phases 0 to 6, in one unattended run on 2026-12-02 (decision D-25): the changes to `auth-service`, all of `catalog-service`, `subscription-service` and `web-frontend`, `compose.yaml`, the CI workflow, the scripts, and the documents in `docs/`. |
| Claude Code (Anthropic), on Debra's Mac, release 2 | The 28 backlog runs of `work/backlog.md` (prompts P-05 to P-09 in `PROMPT_JOURNAL.md`, 2026-12-07), each following `work/RUN-PROTOCOL.md`: spec, acceptance tests, plan, code, full verify, independent review, fixes, records, merge. Every run's spec, assumptions, review and result are in `work/done/<slug>/`. |
| Claude (Anthropic), in the claude.ai chat, release 2.1 | The design: `docs/design/DESIGN.md` and the mockups in `docs/design/reference/`; the catalog data of 100 invented games and their art prompts (`docs/design/gameflix-games.csv`, turned into `games.json` in run 31); the UX backlog (runs 30 to 37). |
| Claude Code (Anthropic), on Debra's Mac, release 2.1 | The UX backlog runs 30 to 37 (prompt P-11 in `PROMPT_JOURNAL.md`, 2026-12-08), under the same protocol: the design's CSS and templates, the 100-game seed loader, the cover import script and drawn covers, the access-check endpoint, and the pages; records in `work/done/30-*` to `work/done/37-*`. |
| ChatGPT (OpenAI), image generation | The painted cover art, 66 covers and the wide Saltglass image (see "Cover art (run 32)" below). |
| Claude Code subagents (fresh contexts started by the main session) | Writing each run's acceptance tests from its `spec.md` before the code, the independent review of each run's diff (`review.md`), and, in runs 25 and 28, drafting some files (the OpenAPI contract files; README, runbook and module READMEs) that the main session then checked. |

`auth-service` started as a copy of Debra's graded `gameflix-auth-service` repository, which was
itself AI-assisted and documented there (its `README.md` and `PROMPT_JOURNAL.md` are kept in
`auth-service/`).

## What the human did
- Debra wrote the requirements (SRS, user stories, architecture, ERD) that the specification
  comes from, chose the scope and the unattended run, and made the decisions marked "Debra" in
  `DECISION_LOG.md`.
- Debra reviews the generated code against `docs/SPEC.md` using `docs/walkthroughs/` and
  `docs/VERIFICATION.md`, checks the browser gates listed in `docs/STATUS.md`, and must be able to
  explain every line before the video (course rule A-14).
- Changes Debra makes are committed with the prefix `Human-written:` and recorded in
  `PROMPT_JOURNAL.md` under "What Debra changed and why".

## How the AI's work was checked
- Release 1: 54 automated tests (JUnit 5, Mockito, MockMvc), all passing. Release 2 counts: `docs/TEST_REPORT.md`.
- Each phase's gate checked with real requests (curl) against the running services and saved in
  `docs/evidence/phase-0.txt` to `phase-5.txt`.
- A clean clone was started with the scripts and re-checked inside Docker.
- Supply chain: CycloneDX SBOMs (Syft) and a Trivy scan that fails on CRITICAL findings. The scan
  caught four CRITICAL Tomcat vulnerabilities, which were then fixed.
- Bugs the checks caught and that were fixed are recorded in the evidence (for example the play
  page's `session` name clash in `docs/evidence/phase-4.txt`).

## How release 2 was checked
- Every run ended with the full `scripts/verify.sh`: the four modules' tests, the JARs, the whole
  Compose stack and `scripts/flow-check.sh` (145 end-to-end checks after run 26). A run could only
  reach `main` with it passing; no run was blocked.
- Acceptance tests were written from each run's spec before its code and seen failing first.
- An independent review (a subagent with no memory of the build) compared each run's diff with its
  spec; every blocker and should-fix finding was fixed and recorded in the run's `review.md`.
- Run 26 scanned the public pages with axe in a headless Chrome; run 27 measured performance
  (`docs/PERFORMANCE.md`); run 28 started a fresh clone by the README alone
  (`docs/evidence/run-28-fresh-clone.txt`).

## Cover art (run 32)

The game covers in `web-frontend/src/main/resources/static/covers/` were generated with
**ChatGPT** (image generation) from prompts written by Claude (in the claude.ai chat), one per
game, in `docs/design/gameflix-games.csv` (column `art_prompt`). Debra generated them and chose
which to keep (D-116); she accepted the first ten as generated, including two with small emblems
that Claude had flagged. Claude Code did not create or edit any artwork: `scripts/import-covers.sh`
only crops each original to 3:4 from the top and resizes it to 600 by 800 (D-118). The originals
are not committed (`cover-originals/` is git-ignored). A game without a cover file (none of the
100 seeded games since commit 82d852d) shows a cover drawn by `CoverController` from fixed shapes
and colours, with no AI involved. The rule against
real products' names and artwork stays (D-23).
Later on 2026-12-08, 56 more ChatGPT covers and a wide Saltglass image were imported, and the 34
games without painted art received filler covers that Claude (in the claude.ai chat) generated
with a Python script, one scene per game (D-129, D-130).

## Where every AI decision is recorded
- `DECISION_LOG.md`: every choice the specification left open, with alternatives and who proposed
  it. Claude Code's proposals stay "Pending review" until Debra accepts them.
- `PROMPT_JOURNAL.md`: each prompt Debra gave and what came out of it.
- Commit messages: `[AI-assisted]` prefix, the SPEC items and decision numbers.
- `docs/TECH_DEBT.md` and `docs/KNOWN_LIMITATIONS.md`: what the AI cut short or left out, and why.

## Limits of the AI's own checks
- Claude Code did not use a real browser to judge the pages (only curl, and in run 26 axe's
  headless Chrome), so the look, keyboard use and screen-reader use of the pages are for Debra to
  check.
- Claude Code's proposals in release 2 (D-80 and later) are "Pending review" in `DECISION_LOG.md`
  until Debra accepts them.
- Claude Code could not read the GitHub Actions results (no `gh` command; private repository);
  Debra confirmed on 2026-12-08 that the runs for the latest commits are green.
- SRS requirement numbers for deferred features were not available to Claude Code, so it left
  them blank rather than guess; Claude (chat) later supplied them from the SRS and they were
  filled in on 2026-12-02 (`docs/KNOWN_LIMITATIONS.md`).
